// Sends queued messages: one try per due row, then success, a retry later, or (WhatsApp) an SMS in its
// place. Module: notifications (module 8). Rules: NTF-02 (fallback to SMS, every send logged), NTF-04
// (queued and retried; a failed provider never blocks the order flow).

package com.microstock.notifications.application

import com.microstock.notifications.domain.ChannelFailure
import com.microstock.notifications.domain.MessageChannel
import com.microstock.notifications.domain.OutgoingMessage
import com.microstock.notifications.domain.RetryRules
import com.microstock.notifications.domain.SenderRules
import com.microstock.notifications.infrastructure.JdbcNotifications
import com.microstock.notifications.infrastructure.NotificationRow
import com.microstock.notifications.infrastructure.NotificationStatus
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** Runs the queue every few seconds (and on demand in tests). */
@Component
class NotificationSender(
    private val messages: JdbcNotifications,
    private val steps: NotificationSendSteps,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * NTF-04: tries every due message once, each in its own transaction.
     *
     * @return how many messages were tried
     */
    @Scheduled(fixedDelayString = "\${microstock.notifications.sender-interval:5s}")
    fun sendDue(): Int {
        var tried = 0
        do {
            val batch = messages.due(Instant.now(clock), BATCH)
            batch.forEach { id ->
                runCatching { steps.sendOne(id) }.onFailure { log.error("Notification {} could not be processed", id, it) }
            }
            tried += batch.size
        } while (batch.size == BATCH)
        return tried
    }

    private companion object {
        const val BATCH = 50
    }
}

/** The transactional step of [NotificationSender]. */
@Component
class NotificationSendSteps(
    private val messages: JdbcNotifications,
    private val queue: NotificationQueue,
    private val channels: List<MessageChannel>,
    private val settings: SettingsService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Sends one queued message (skipped if another sender holds it or it is no longer queued). Any provider
     * error, even an unexpected one, counts as a failed try so one bad message can't jam the queue.
     */
    @Suppress("TooGenericExceptionCaught")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun sendOne(id: UUID) {
        val row = messages.find(id, lock = true) ?: return
        if (row.status != NotificationStatus.QUEUED) return
        val now = Instant.now(clock)
        val provider = channels.firstOrNull { it.channel == row.channel }
        try {
            if (provider == null) throw ChannelFailure("No provider for ${row.channel}")
            val receipt = provider.send(outgoing(row))
            // NTF-02: every send is logged with its outcome.
            messages.markSent(row.id, receipt.provider, receipt.providerMessageId, now)
        } catch (failure: RuntimeException) {
            failed(row, provider?.provider, failure.message ?: "Provider error", now)
        }
    }

    private fun failed(
        row: NotificationRow,
        provider: String?,
        error: String,
        now: Instant,
    ) {
        val fallback = row.fallbackChannel
        if (fallback != null) {
            // NTF-02: WhatsApp failed, so the message goes by SMS at once instead of waiting for retries.
            messages.markAttemptFailed(row.id, provider, "$error; sent by ${fallback.name} instead", null, now)
            queue.enqueueFallback(row, fallback)
            return
        }
        // NTF-04: try again later, `notifications.retryMinutes` × tries, up to `notifications.maxAttempts`.
        val next =
            RetryRules.nextAttempt(
                attempts = row.attempts + 1,
                maxAttempts = settings.number(SettingKey.NOTIFICATIONS_MAX_ATTEMPTS, row.cityId),
                retryMinutes = settings.number(SettingKey.NOTIFICATIONS_RETRY_MINUTES, row.cityId),
                now = now,
            )
        messages.markAttemptFailed(row.id, provider, error, next, now)
        if (next == null) log.warn("Notification {} ({}) failed for good: {}", row.id, row.templateKey, error)
    }

    // NTF-01: the brand's name as sender for customers; the network's name only in the small print.
    private fun outgoing(row: NotificationRow) =
        OutgoingMessage(
            address = row.address,
            senderName = row.senderName,
            subject = row.subject,
            text = SenderRules.fullText(row.audience, null, row.body, row.smallPrint),
            providerTemplateId = null,
            idempotencyKey = row.id.toString(),
        )
}
