// Turns a planned message into a queued row: picks the first channel, the template in the recipient's
// language, fills it in and names the sender. Module: notifications (module 8).
// Rules: NTF-01 (brand as sender), NTF-02 (channel chain), NTF-03 (language), NTF-04 (queue, don't send).

package com.microstock.notifications.application

import com.microstock.notifications.NotificationsProperties
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.domain.FallbackRules
import com.microstock.notifications.domain.Languages
import com.microstock.notifications.domain.SenderRules
import com.microstock.notifications.domain.Template
import com.microstock.notifications.domain.TemplateRenderer
import com.microstock.notifications.infrastructure.JdbcNotifications
import com.microstock.notifications.infrastructure.JdbcTemplates
import com.microstock.notifications.infrastructure.NotificationRow
import com.microstock.notifications.infrastructure.NotificationStatus
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * A message to send, before a channel and template are chosen.
 *
 * @property templateKey e.g. `order_paid.customer`
 * @property variables values for the template's placeholders
 * @property brandName the brand the message is about; customer messages go out in its name (NTF-01)
 * @property dedupeKey unique per message; the same key never queues twice
 */
data class PlannedMessage(
    val templateKey: String,
    val recipient: Recipient,
    val variables: Map<String, String>,
    val cityId: CityId?,
    val orderId: OrderId? = null,
    val brandId: BrandId? = null,
    val brandName: String? = null,
    val dedupeKey: String,
)

/** The event a message reacts to, stored with it for the log. */
data class EventRef(
    val id: UUID?,
    val type: String?,
)

/** Adds messages to the queue. Never calls a provider (NTF-04). */
@Component
class NotificationQueue(
    private val messages: JdbcNotifications,
    private val templates: JdbcTemplates,
    private val properties: NotificationsProperties,
    private val clock: Clock,
) {
    /**
     * Queues [plan] on the recipient's first channel. A recipient who turned every channel off gets a
     * `SKIPPED` row; a missing template a `FAILED` one, so ops see both in the log.
     *
     * @return the new row's ID, or null when the same message was already queued
     */
    fun enqueue(
        plan: PlannedMessage,
        event: EventRef,
    ): UUID? {
        val channel = plan.recipient.chain.firstOrNull()
        val address = channel?.let(plan.recipient::addressFor)
        if (channel == null ||
            address == null
        ) {
            return insert(plan, event, Channel.SMS, null, NotificationStatus.SKIPPED, "No channel to reach them")
        }
        return insert(plan, event, channel, templateFor(plan, channel), NotificationStatus.QUEUED, null)
    }

    /**
     * NTF-02: queues the SMS that replaces a failed WhatsApp message, filled in from the SMS template with
     * the values of the original.
     */
    fun enqueueFallback(
        failed: NotificationRow,
        channel: Channel,
    ): UUID? {
        val plan =
            PlannedMessage(
                templateKey = failed.templateKey,
                recipient =
                    Recipient(
                        failed.audience,
                        failed.recipientType,
                        failed.recipientId,
                        failed.recipientLabel,
                        failed.address,
                        null,
                        failed.language,
                        listOf(channel),
                    ),
                variables = failed.variables,
                cityId = failed.cityId,
                orderId = failed.orderId,
                brandId = failed.brandId,
                brandName = failed.senderName.takeIf { failed.brandId != null },
                dedupeKey = "${failed.dedupeKey}:${channel.name.lowercase()}",
            )
        return insert(
            plan,
            EventRef(failed.eventId, failed.eventType),
            channel,
            templateFor(plan, channel),
            NotificationStatus.QUEUED,
            null,
            failed.id,
        )
    }

    // NTF-03: the recipient's language, falling back to English when that template is missing.
    private fun templateFor(
        plan: PlannedMessage,
        channel: Channel,
    ): Template? =
        templates.resolve(plan.templateKey, channel, plan.recipient.language, plan.cityId)
            ?: templates.resolve(plan.templateKey, channel, Languages.ENGLISH, plan.cityId)

    @Suppress("LongParameterList")
    private fun insert(
        plan: PlannedMessage,
        event: EventRef,
        channel: Channel,
        template: Template?,
        wanted: NotificationStatus,
        reason: String?,
        fallbackOf: UUID? = null,
    ): UUID? {
        val now = Instant.now(clock)
        val audience = plan.recipient.audience
        val rendered = template?.let { render(it, plan) }
        val status = if (wanted == NotificationStatus.QUEUED && rendered == null) NotificationStatus.FAILED else wanted
        val row =
            NotificationRow(
                id = UuidV7.next(),
                cityId = plan.cityId,
                dedupeKey = plan.dedupeKey,
                eventId = event.id,
                eventType = event.type,
                templateKey = plan.templateKey,
                audience = audience,
                recipientType = plan.recipient.type,
                recipientId = plan.recipient.id,
                recipientLabel = plan.recipient.label,
                address = plan.recipient.addressFor(channel) ?: plan.recipient.phone ?: plan.recipient.email ?: "-",
                channel = channel,
                language = template?.language ?: plan.recipient.language,
                senderName = SenderRules.senderName(audience, plan.brandName, properties.networkName),
                subject = rendered?.first,
                body = rendered?.second ?: "",
                smallPrint = template?.smallPrint,
                variables = plan.variables,
                orderId = plan.orderId,
                brandId = plan.brandId,
                status = status,
                nextAttemptAt = now.takeIf { status == NotificationStatus.QUEUED },
                lastError = reason ?: if (status == NotificationStatus.FAILED) renderError(template, plan) else null,
                fallbackChannel = FallbackRules.fallbackAfter(channel, plan.recipient.chain),
                fallbackOf = fallbackOf,
            )
        return row.id.takeIf { messages.insert(row) }
    }

    // Subject and body, or null when a placeholder has no value. NTF-01: a customer body opens with the brand.
    private fun render(
        template: Template,
        plan: PlannedMessage,
    ): Pair<String?, String>? =
        runCatching {
            val body = TemplateRenderer.render(template.body, plan.variables)
            val opened = SenderRules.fullText(plan.recipient.audience, plan.brandName, body, null)
            template.subject?.let { TemplateRenderer.render(it, plan.variables) } to opened
        }.getOrNull()

    private fun renderError(
        template: Template?,
        plan: PlannedMessage,
    ): String =
        if (template == null) {
            "No template for ${plan.templateKey}"
        } else {
            "Template needs ${(TemplateRenderer.placeholders(template.body) - plan.variables.keys).joinToString()}"
        }
}
