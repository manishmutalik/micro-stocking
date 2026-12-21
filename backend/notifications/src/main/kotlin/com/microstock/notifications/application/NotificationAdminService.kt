// The ops console's view of messages and templates, and people's own channel preferences.
// Module: notifications (module 8). Rules: NTF-01 (template checks), NTF-02 (every send logged),
// OPS-01 (template edits need a reason and are audited), OPS-02 (only admins edit templates).

package com.microstock.notifications.application

import com.microstock.notifications.NotificationsProperties
import com.microstock.notifications.domain.Languages
import com.microstock.notifications.domain.MessageCatalog
import com.microstock.notifications.domain.Template
import com.microstock.notifications.domain.TemplateRules
import com.microstock.notifications.infrastructure.JdbcNotifications
import com.microstock.notifications.infrastructure.JdbcPreferences
import com.microstock.notifications.infrastructure.JdbcTemplates
import com.microstock.notifications.infrastructure.NotificationFilter
import com.microstock.notifications.infrastructure.NotificationRow
import com.microstock.notifications.infrastructure.NotificationStatus
import com.microstock.notifications.infrastructure.PreferenceRow
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.OrderId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * One message as ops see it. The address is masked: ops need to know a message went out, not the number.
 *
 * @property text the full text as sent, small print included
 * @property fallbackOf the WhatsApp message this SMS replaced (NTF-02)
 * @property replacedBySms this WhatsApp message failed and an SMS went in its place (NTF-02)
 */
data class NotificationView(
    val id: UUID,
    val createdAt: Instant?,
    val eventType: String?,
    val templateKey: String,
    val audience: String,
    val recipient: String,
    val address: String,
    val channel: String,
    val language: String,
    val senderName: String,
    val subject: String?,
    val text: String,
    val status: String,
    val attempts: Int,
    val nextAttemptAt: Instant?,
    val provider: String?,
    val lastError: String?,
    val orderId: UUID?,
    val fallbackOf: UUID?,
    val replacedBySms: Boolean,
    val sentAt: Instant?,
)

/**
 * The message log.
 *
 * @property last24h how many messages of each status were created in the last 24 hours
 */
data class NotificationLogView(
    val last24h: Map<String, Int>,
    val messages: List<NotificationView>,
)

/**
 * A template as ops see it.
 *
 * @property placeholders the values this message can fill in
 */
data class TemplateView(
    val id: UUID,
    val key: String,
    val audience: String,
    val channel: String?,
    val language: String,
    val subject: String?,
    val body: String,
    val smallPrint: String?,
    val active: Boolean,
    val placeholders: List<String>,
)

/** What an admin changes in a template (OPS-01: with a reason). */
data class TemplateEdit(
    val subject: String?,
    val body: String,
    val smallPrint: String?,
    val active: Boolean,
    val reason: String,
)

/**
 * Someone's channel and language choices.
 *
 * @property language `en`, `hi` or `mr`; for stockists it comes from their profile and is not changed here
 */
data class PreferencesView(
    val whatsappEnabled: Boolean,
    val smsEnabled: Boolean,
    val language: String?,
)

/** Ops and self-service use cases of the notifications module. */
@Service
class NotificationAdminService(
    private val messages: JdbcNotifications,
    private val templates: JdbcTemplates,
    private val preferences: JdbcPreferences,
    private val audit: AuditLog,
    private val properties: NotificationsProperties,
    private val clock: Clock,
) {
    /** NTF-02: the message log, newest first, with counts for the last 24 hours. */
    @Transactional(readOnly = true)
    fun log(filter: NotificationFilter): NotificationLogView =
        NotificationLogView(
            last24h = messages.countsSince(filter.cityId, Instant.now(clock).minus(Duration.ofHours(DAY_HOURS))).mapKeys { it.key.name },
            messages = messages.list(filter).map(::view),
        )

    /** The messages about one order, oldest first. */
    @Transactional(readOnly = true)
    fun forOrder(orderId: OrderId): List<NotificationView> =
        messages.list(NotificationFilter(orderId = orderId, limit = MAX_PER_ORDER)).map(::view).reversed()

    /** Queues a failed message again. @throws ValidationException if it hasn't failed */
    @Transactional
    fun retry(
        id: UUID,
        actor: AuthenticatedUser,
    ): NotificationView {
        val row = messages.find(id) ?: throw NotFoundException("Message", id)
        if (row.templateKey == OTP_KEY) throw ValidationException("Sign-in codes can't be sent again; the person asks for a new one.")
        if (row.fallbackChannel != null && row.status == NotificationStatus.FAILED) {
            throw ValidationException("This message already went by SMS instead (NTF-02).")
        }
        if (!messages.requeue(id, Instant.now(clock))) throw ValidationException("Only failed messages can be sent again.")
        audit.record(
            AuditEntry(AuditCategory.OPERATIONS, "notification.retried", "Notification", id.toString(), actor.auditLabel(), row.cityId),
        )
        return view(requireNotNull(messages.find(id)))
    }

    /** Every template, with the values each can use. */
    @Transactional(readOnly = true)
    fun templates(): List<TemplateView> = templates.all().map { it.view(allowedPlaceholders(it.key)) }

    /**
     * OPS-02: an admin edits a template; OPS-01: with a reason, audited. NTF-01 is checked for customer messages.
     *
     * @throws DomainException with FORBIDDEN for non-admins, ValidationException for a bad edit
     */
    @Transactional
    fun updateTemplate(
        id: UUID,
        edit: TemplateEdit,
        actor: AuthenticatedUser,
    ): TemplateView {
        if (!actor.hasRole(Role.ADMIN)) throw DomainException(ErrorCode.FORBIDDEN, "Only admins can change message templates.")
        if (edit.reason.isBlank()) throw ValidationException("Please say why you are changing this message.")
        val before = templates.find(id) ?: throw NotFoundException("Template", id)
        val allowed = allowedPlaceholders(before.key)
        TemplateRules.checkEdit(before.key, edit.body, edit.subject, allowed, properties.networkName)
        templates.update(
            id,
            edit.subject?.ifBlank { null },
            edit.body.trim(),
            edit.smallPrint?.ifBlank { null },
            edit.active,
            actor.auditLabel(),
        )
        val after = requireNotNull(templates.find(id))
        auditTemplateEdit(before, after, edit.reason.trim(), actor)
        return after.view(allowed)
    }

    // OPS-01: who changed which template, why, and the text before and after.
    private fun auditTemplateEdit(
        before: Template,
        after: Template,
        reason: String,
        actor: AuthenticatedUser,
    ) {
        fun snapshot(t: Template) = mapOf("subject" to t.subject, "body" to t.body, "smallPrint" to t.smallPrint, "active" to t.active)
        audit.record(
            AuditEntry(
                category = AuditCategory.SETTINGS,
                action = "notification-template.updated",
                entityType = "NotificationTemplate",
                entityId = "${before.key}/${before.language}",
                actor = actor.auditLabel(),
                reason = reason,
                before = snapshot(before),
                after = snapshot(after),
            ),
        )
    }

    /** The caller's own preferences (brand team member or stockist). */
    @Transactional(readOnly = true)
    fun myPreferences(user: AuthenticatedUser): PreferencesView {
        val (type, id) = recipientKey(user)
        val row = preferences.find(type, id)
        return PreferencesView(row?.whatsappEnabled ?: true, row?.smsEnabled ?: true, row?.language)
    }

    /**
     * Saves the caller's preferences. At least one phone channel must stay on, so nobody silently stops
     * hearing about orders.
     */
    @Transactional
    fun savePreferences(
        user: AuthenticatedUser,
        wanted: PreferencesView,
    ): PreferencesView {
        val (type, id) = recipientKey(user)
        if (!wanted.whatsappEnabled &&
            !wanted.smsEnabled
        ) {
            throw ValidationException("Keep WhatsApp or SMS on so you still hear about orders.")
        }
        val language = wanted.language?.takeIf { type == BRAND_USER }
        if (language != null && language !in Languages.SUPPORTED) throw ValidationException("Choose English, Hindi or Marathi.")
        preferences.save(PreferenceRow(type, id, wanted.whatsappEnabled, wanted.smsEnabled, language), user.cityId)
        return myPreferences(user)
    }

    // The values a message can fill in, fixed in code (MessageCatalog) whatever the current text uses.
    private fun allowedPlaceholders(key: String): Set<String> = MessageCatalog.placeholdersOf(key).toSortedSet()

    private fun recipientKey(user: AuthenticatedUser): Pair<String, String> =
        when {
            user.stockistId != null && Role.STOCKIST in user.roles -> STOCKIST to user.stockistId.toString()
            user.brandId != null && Role.BRAND_USER in user.roles -> BRAND_USER to user.userId.toString()
            else -> throw DomainException(ErrorCode.FORBIDDEN, "Only brand team members and stockists have message preferences.")
        }

    private fun Template.view(allowed: Set<String>) =
        TemplateView(id, key, audience.name, channel?.name, language, subject, body, smallPrint, active, allowed.toList())

    private fun view(row: NotificationRow) =
        NotificationView(
            id = row.id,
            createdAt = row.createdAt,
            eventType = row.eventType,
            templateKey = row.templateKey,
            audience = row.audience.name,
            recipient = row.recipientLabel,
            address = mask(row.address),
            channel = row.channel.name,
            language = row.language,
            senderName = row.senderName,
            subject = row.subject,
            text = if (row.smallPrint.isNullOrBlank()) row.body else "${row.body}\n\n${row.smallPrint}",
            status = row.status.name,
            attempts = row.attempts,
            nextAttemptAt = row.nextAttemptAt.takeIf { row.status == NotificationStatus.QUEUED },
            provider = row.provider,
            lastError = row.lastError,
            orderId = row.orderId?.value,
            fallbackOf = row.fallbackOf,
            replacedBySms = row.status == NotificationStatus.FAILED && row.fallbackChannel != null,
            sentAt = row.sentAt,
        )

    private fun mask(address: String): String =
        when {
            address.contains('@') -> address.first() + "***" + address.substring(address.indexOf('@'))
            address.length > VISIBLE_DIGITS -> "•••• " + address.takeLast(VISIBLE_DIGITS)
            else -> address
        }

    private companion object {
        const val BRAND_USER = "BRAND_USER"
        const val STOCKIST = "STOCKIST"
        const val OTP_KEY = "otp.user"
        const val DAY_HOURS = 24L
        const val MAX_PER_ORDER = 200
        const val VISIBLE_DIGITS = 4
    }
}
