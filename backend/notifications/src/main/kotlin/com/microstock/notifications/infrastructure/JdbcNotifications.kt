// Database access for the notifications module (module 8): messages, templates and preferences.
// Rules: NTF-02 (fallback rows), NTF-03 (template per language), NTF-04 (queue and retries).

package com.microstock.notifications.infrastructure

import com.microstock.notifications.domain.Audience
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.domain.Template
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** Message status. `SKIPPED`: the recipient turned every channel off. */
enum class NotificationStatus { QUEUED, SENT, FAILED, SKIPPED }

/**
 * One message on one channel.
 *
 * @property dedupeKey unique per message, so a redelivered event or a repeated status never sends twice
 * @property recipientType `CUSTOMER`, `BRAND_USER`, `STOCKIST`, `STAFF` or `PHONE`
 * @property address phone (E.164) or email
 * @property variables the values the text was filled with, kept so an SMS fallback can use its own template
 * @property fallbackChannel NTF-02: where to go if this channel fails (SMS after WhatsApp), or null
 * @property fallbackOf the WhatsApp message this SMS replaces (NTF-02)
 */
data class NotificationRow(
    val id: UUID,
    val cityId: CityId?,
    val dedupeKey: String,
    val eventId: UUID?,
    val eventType: String?,
    val templateKey: String,
    val audience: Audience,
    val recipientType: String,
    val recipientId: String,
    val recipientLabel: String,
    val address: String,
    val channel: Channel,
    val language: String,
    val senderName: String,
    val subject: String?,
    val body: String,
    val smallPrint: String?,
    val variables: Map<String, String>,
    val orderId: OrderId?,
    val brandId: BrandId?,
    val status: NotificationStatus,
    val attempts: Int = 0,
    val nextAttemptAt: Instant? = null,
    val provider: String? = null,
    val providerMessageId: String? = null,
    val lastError: String? = null,
    val fallbackChannel: Channel? = null,
    val fallbackOf: UUID? = null,
    val createdAt: Instant? = null,
    val sentAt: Instant? = null,
)

/** Filters for the ops message log. */
data class NotificationFilter(
    val cityId: CityId? = null,
    val orderId: OrderId? = null,
    val status: NotificationStatus? = null,
    val audience: Audience? = null,
    val limit: Int = 100,
)

/** The `notifications` table. */
@Repository
class JdbcNotifications(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /** Adds a message. @return false when a message with the same dedupe key already exists */
    fun insert(row: NotificationRow): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO notifications (id, city_id, dedupe_key, event_id, event_type, template_key, audience,
                    recipient_type, recipient_id, recipient_label, address, channel, language, sender_name, subject,
                    body, small_print, variables, order_id, brand_id, status, attempts, next_attempt_at, provider,
                    provider_message_id, last_error, fallback_channel, fallback_of, sent_at)
                VALUES (:id, :cityId, :dedupeKey, :eventId, :eventType, :templateKey, :audience, :recipientType,
                    :recipientId, :recipientLabel, :address, :channel, :language, :senderName, :subject, :body,
                    :smallPrint, CAST(:variables AS jsonb), :orderId, :brandId, :status, :attempts, :nextAttemptAt,
                    :provider, :providerMessageId, :lastError, :fallbackChannel, :fallbackOf, :sentAt)
                ON CONFLICT (dedupe_key) DO NOTHING
                """.trimIndent(),
            ).params(params(row))
            .update() == 1

    private fun params(row: NotificationRow): Map<String, Any?> =
        mapOf(
            "id" to row.id,
            "cityId" to row.cityId?.value,
            "dedupeKey" to row.dedupeKey,
            "eventId" to row.eventId,
            "eventType" to row.eventType,
            "templateKey" to row.templateKey,
            "audience" to row.audience.name,
            "recipientType" to row.recipientType,
            "recipientId" to row.recipientId,
            "recipientLabel" to row.recipientLabel,
            "address" to row.address,
            "channel" to row.channel.name,
            "language" to row.language,
            "senderName" to row.senderName,
            "subject" to row.subject,
            "body" to row.body,
            "smallPrint" to row.smallPrint,
            "variables" to objectMapper.writeValueAsString(row.variables),
            "orderId" to row.orderId?.value,
            "brandId" to row.brandId?.value,
            "status" to row.status.name,
            "attempts" to row.attempts,
            "nextAttemptAt" to row.nextAttemptAt?.let(Timestamp::from),
            "provider" to row.provider,
            "providerMessageId" to row.providerMessageId,
            "lastError" to row.lastError,
            "fallbackChannel" to row.fallbackChannel?.name,
            "fallbackOf" to row.fallbackOf,
            "sentAt" to row.sentAt?.let(Timestamp::from),
        )

    /** IDs of queued messages due by [now], oldest first. */
    fun due(
        now: Instant,
        limit: Int,
    ): List<UUID> =
        jdbc
            .sql(
                "SELECT id FROM notifications WHERE status = 'QUEUED' AND next_attempt_at <= :now " +
                    "ORDER BY next_attempt_at LIMIT :limit",
            ).param("now", Timestamp.from(now))
            .param("limit", limit)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .list()

    /** One message; with [lock], locked for sending (skipped if another sender holds it). */
    fun find(
        id: UUID,
        lock: Boolean = false,
    ): NotificationRow? =
        jdbc
            .sql("SELECT * FROM notifications WHERE id = :id" + if (lock) " FOR UPDATE SKIP LOCKED" else "")
            .param("id", id)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** Records a successful send. */
    fun markSent(
        id: UUID,
        provider: String,
        providerMessageId: String,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE notifications SET status = 'SENT', attempts = attempts + 1, provider = :provider,
                    provider_message_id = :pmid, sent_at = :at, next_attempt_at = NULL, last_error = NULL, updated_at = :at
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("provider", provider)
            .param("pmid", providerMessageId)
            .param("at", Timestamp.from(at))
            .update()
    }

    /** Records a failed try: queued again for [nextAttemptAt], or failed for good when it is null (NTF-04). */
    fun markAttemptFailed(
        id: UUID,
        provider: String?,
        error: String,
        nextAttemptAt: Instant?,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE notifications SET attempts = attempts + 1, provider = COALESCE(:provider, provider),
                    last_error = :error, next_attempt_at = :next,
                    status = CASE WHEN CAST(:next AS timestamptz) IS NULL THEN 'FAILED' ELSE 'QUEUED' END, updated_at = :at
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("provider", provider)
            .param("error", error.take(MAX_ERROR))
            .param("next", nextAttemptAt?.let(Timestamp::from))
            .param("at", Timestamp.from(at))
            .update()
    }

    /** Queues a failed message again (ops "send again"). */
    fun requeue(
        id: UUID,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                "UPDATE notifications SET status = 'QUEUED', attempts = 0, next_attempt_at = :at, updated_at = :at " +
                    "WHERE id = :id AND status = 'FAILED'",
            ).param("id", id)
            .param("at", Timestamp.from(at))
            .update() == 1

    /** The message log, newest first. */
    fun list(filter: NotificationFilter): List<NotificationRow> {
        val where = mutableListOf("TRUE")
        val params = mutableMapOf<String, Any?>("limit" to filter.limit)
        filter.cityId?.let {
            where += "city_id = :cityId"
            params["cityId"] = it.value
        }
        filter.orderId?.let {
            where += "order_id = :orderId"
            params["orderId"] = it.value
        }
        filter.status?.let {
            where += "status = :status"
            params["status"] = it.name
        }
        filter.audience?.let {
            where += "audience = :audience"
            params["audience"] = it.name
        }
        return jdbc
            .sql("SELECT * FROM notifications WHERE ${where.joinToString(" AND ")} ORDER BY created_at DESC, id DESC LIMIT :limit")
            .params(params)
            .query { rs, _ -> row(rs) }
            .list()
    }

    /** How many messages of each status since [since], for the log's header. */
    fun countsSince(
        cityId: CityId?,
        since: Instant,
    ): Map<NotificationStatus, Int> =
        jdbc
            .sql(
                "SELECT status, count(*) AS n FROM notifications WHERE created_at >= :since " +
                    "AND (CAST(:cityId AS uuid) IS NULL OR city_id = :cityId) GROUP BY status",
            ).param("since", Timestamp.from(since))
            .param("cityId", cityId?.value)
            .query { rs, _ -> NotificationStatus.valueOf(rs.getString("status")) to rs.getInt("n") }
            .list()
            .toMap()

    private fun row(rs: ResultSet) =
        NotificationRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = rs.getObject("city_id", UUID::class.java)?.let(::CityId),
            dedupeKey = rs.getString("dedupe_key"),
            eventId = rs.getObject("event_id", UUID::class.java),
            eventType = rs.getString("event_type"),
            templateKey = rs.getString("template_key"),
            audience = Audience.valueOf(rs.getString("audience")),
            recipientType = rs.getString("recipient_type"),
            recipientId = rs.getString("recipient_id"),
            recipientLabel = rs.getString("recipient_label"),
            address = rs.getString("address"),
            channel = Channel.valueOf(rs.getString("channel")),
            language = rs.getString("language"),
            senderName = rs.getString("sender_name"),
            subject = rs.getString("subject"),
            body = rs.getString("body"),
            smallPrint = rs.getString("small_print"),
            variables = readVariables(rs.getString("variables")),
            orderId = rs.getObject("order_id", UUID::class.java)?.let(::OrderId),
            brandId = rs.getObject("brand_id", UUID::class.java)?.let(::BrandId),
            status = NotificationStatus.valueOf(rs.getString("status")),
            attempts = rs.getInt("attempts"),
            nextAttemptAt = rs.getTimestamp("next_attempt_at")?.toInstant(),
            provider = rs.getString("provider"),
            providerMessageId = rs.getString("provider_message_id"),
            lastError = rs.getString("last_error"),
            fallbackChannel = rs.getString("fallback_channel")?.let(Channel::valueOf),
            fallbackOf = rs.getObject("fallback_of", UUID::class.java),
            createdAt = rs.getTimestamp("created_at")?.toInstant(),
            sentAt = rs.getTimestamp("sent_at")?.toInstant(),
        )

    private fun readVariables(json: String): Map<String, String> =
        objectMapper.readTree(json).properties().associate { (k, v) -> k to v.asString() }

    private companion object {
        const val MAX_ERROR = 500
    }
}

/** The `notification_templates` table. */
@Repository
class JdbcTemplates(
    private val jdbc: JdbcClient,
) {
    /**
     * NTF-03: the active template for [key] on [channel] in [language], or null. A city's own row wins
     * over the network-wide one, and a channel-specific row over the "any phone channel" one.
     */
    fun resolve(
        key: String,
        channel: Channel,
        language: String,
        cityId: CityId?,
    ): Template? =
        jdbc
            .sql(
                """
                SELECT * FROM notification_templates
                WHERE template_key = :key AND language = :language AND active
                  AND (channel = :channel OR (channel IS NULL AND :channel <> 'EMAIL'))
                  AND (city_id IS NULL OR city_id = :cityId)
                ORDER BY city_id NULLS LAST, channel NULLS LAST
                LIMIT 1
                """.trimIndent(),
            ).param("key", key)
            .param("language", language)
            .param("channel", channel.name)
            .param("cityId", cityId?.value)
            .query { rs, _ -> template(rs) }
            .optional()
            .orElse(null)

    /** Every template, by message and language. */
    fun all(): List<Template> =
        jdbc
            .sql("SELECT * FROM notification_templates ORDER BY template_key, channel NULLS FIRST, language")
            .query { rs, _ -> template(rs) }
            .list()

    /** One template, or null. */
    fun find(id: UUID): Template? =
        jdbc
            .sql("SELECT * FROM notification_templates WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> template(rs) }
            .optional()
            .orElse(null)

    /** Saves an edit. */
    fun update(
        id: UUID,
        subject: String?,
        body: String,
        smallPrint: String?,
        active: Boolean,
        actor: String,
    ) {
        jdbc
            .sql(
                """
                UPDATE notification_templates SET subject = :subject, body = :body, small_print = :smallPrint,
                    active = :active, updated_by = :actor, updated_at = now()
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("subject", subject)
            .param("body", body)
            .param("smallPrint", smallPrint)
            .param("active", active)
            .param("actor", actor)
            .update()
    }

    private fun template(rs: ResultSet) =
        Template(
            id = rs.getObject("id", UUID::class.java),
            key = rs.getString("template_key"),
            channel = rs.getString("channel")?.let(Channel::valueOf),
            language = rs.getString("language"),
            subject = rs.getString("subject"),
            body = rs.getString("body"),
            smallPrint = rs.getString("small_print"),
            providerTemplateId = rs.getString("provider_template_id"),
            active = rs.getBoolean("active"),
        )
}

/**
 * A recipient's choices.
 *
 * @property recipientType `BRAND_USER` (keyed by user ID) or `STOCKIST` (keyed by stockist ID)
 */
data class PreferenceRow(
    val recipientType: String,
    val recipientId: String,
    val whatsappEnabled: Boolean,
    val smsEnabled: Boolean,
    val language: String?,
)

/** The `notification_preferences` table. */
@Repository
class JdbcPreferences(
    private val jdbc: JdbcClient,
) {
    /** The recipient's preferences, or null when they never changed them. */
    fun find(
        recipientType: String,
        recipientId: String,
    ): PreferenceRow? =
        jdbc
            .sql("SELECT * FROM notification_preferences WHERE recipient_type = :type AND recipient_id = :id")
            .param("type", recipientType)
            .param("id", recipientId)
            .query { rs, _ ->
                PreferenceRow(
                    rs.getString("recipient_type"),
                    rs.getString("recipient_id"),
                    rs.getBoolean("whatsapp_enabled"),
                    rs.getBoolean("sms_enabled"),
                    rs.getString("language"),
                )
            }.optional()
            .orElse(null)

    /** Creates or replaces the recipient's preferences. */
    fun save(
        row: PreferenceRow,
        cityId: CityId?,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO notification_preferences (id, city_id, recipient_type, recipient_id, whatsapp_enabled,
                    sms_enabled, language)
                VALUES (:id, :cityId, :type, :rid, :wa, :sms, :language)
                ON CONFLICT (recipient_type, recipient_id) DO UPDATE SET whatsapp_enabled = EXCLUDED.whatsapp_enabled,
                    sms_enabled = EXCLUDED.sms_enabled, language = EXCLUDED.language, updated_at = now()
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("cityId", cityId?.value)
            .param("type", row.recipientType)
            .param("rid", row.recipientId)
            .param("wa", row.whatsappEnabled)
            .param("sms", row.smsEnabled)
            .param("language", row.language)
            .update()
    }
}
