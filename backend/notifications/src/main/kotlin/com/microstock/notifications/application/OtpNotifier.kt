// Sign-in codes by SMS for the identity module. Module: notifications (module 8).
// Rules: IDN-01 (codes), NTF-02 (every send logged), NTF-04 (a failed provider never blocks sign-in).

package com.microstock.notifications.application

import com.microstock.identity.api.OtpMessenger
import com.microstock.notifications.NotificationsProperties
import com.microstock.notifications.domain.Audience
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.domain.ChannelFailure
import com.microstock.notifications.domain.ChannelReceipt
import com.microstock.notifications.domain.Languages
import com.microstock.notifications.domain.MessageChannel
import com.microstock.notifications.domain.OutgoingMessage
import com.microstock.notifications.domain.Template
import com.microstock.notifications.domain.TemplateRenderer
import com.microstock.notifications.infrastructure.JdbcNotifications
import com.microstock.notifications.infrastructure.JdbcTemplates
import com.microstock.notifications.infrastructure.NotificationRow
import com.microstock.notifications.infrastructure.NotificationStatus
import com.microstock.shared.api.ids.UuidV7
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

/**
 * Sends a sign-in code straight away by SMS (a code is useless if it waits in a queue, so it is not
 * retried: people ask for a new one). The log keeps the message with the code hidden.
 */
@Component
class OtpNotifier(
    private val templates: JdbcTemplates,
    private val messages: JdbcNotifications,
    private val channels: List<MessageChannel>,
    private val settings: SettingsService,
    private val properties: NotificationsProperties,
    private val clock: Clock,
) : OtpMessenger {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun sendOtp(
        phone: String,
        code: String,
        purpose: String,
    ) {
        val template = templates.resolve(KEY, Channel.SMS, Languages.ENGLISH, null)
        if (template == null) {
            log.error("No {} template: sign-in code not sent", KEY)
            return
        }
        val values = mapOf("code" to code, "minutes" to settings.number(SettingKey.OTP_VALID_MINUTES).toString())
        val id = UuidV7.next()
        val now = Instant.now(clock)
        val sms = channels.firstOrNull { it.channel == Channel.SMS }
        val outcome =
            runCatching {
                val provider = sms ?: throw ChannelFailure("No SMS provider")
                provider.send(
                    OutgoingMessage(
                        phone,
                        properties.networkName,
                        null,
                        TemplateRenderer.render(template.body, values),
                        template.providerTemplateId,
                        id.toString(),
                    ),
                )
            }
        // NTF-04: a failing provider is logged, never thrown at sign-in; the person can ask for a new code.
        outcome.exceptionOrNull()?.let { log.warn("Sign-in code SMS failed: {}", it.message) }
        val receipt = outcome.getOrNull()
        messages.insert(logRow(id, phone, purpose, template, values, receipt, sms?.provider, outcome.exceptionOrNull()?.message, now))
    }

    // The log entry of a send. The code is never stored: the text keeps it hidden.
    @Suppress("LongParameterList")
    private fun logRow(
        id: java.util.UUID,
        phone: String,
        purpose: String,
        template: Template,
        values: Map<String, String>,
        receipt: ChannelReceipt?,
        provider: String?,
        error: String?,
        now: Instant,
    ) = NotificationRow(
        id = id,
        cityId = null,
        dedupeKey = "otp:$id",
        eventId = null,
        eventType = "OtpRequested:$purpose",
        templateKey = KEY,
        audience = Audience.USER,
        recipientType = "PHONE",
        recipientId = phone.takeLast(VISIBLE_DIGITS),
        recipientLabel = "Sign-in code",
        address = phone,
        channel = Channel.SMS,
        language = template.language,
        senderName = properties.networkName,
        subject = null,
        body = TemplateRenderer.render(template.body, values + ("code" to "••••••")),
        smallPrint = null,
        variables = emptyMap(),
        orderId = null,
        brandId = null,
        status = if (receipt != null) NotificationStatus.SENT else NotificationStatus.FAILED,
        attempts = 1,
        provider = receipt?.provider ?: provider,
        providerMessageId = receipt?.providerMessageId,
        lastError = error,
        sentAt = now.takeIf { receipt != null },
    )

    private companion object {
        const val KEY = "otp.user"
        const val VISIBLE_DIGITS = 4
    }
}
