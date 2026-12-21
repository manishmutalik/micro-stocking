// The building blocks of a message: channels, audiences, languages, and the MessageChannel interface
// that every provider (WhatsApp, SMS, push, email) implements. Module: notifications (module 8).
// Rules: NTF-02 (WhatsApp then SMS), NTF-03 (three languages).

package com.microstock.notifications.domain

/** How a message travels. */
enum class Channel {
    /** WhatsApp Business, through a provider such as Gupshup or Interakt. */
    WHATSAPP,

    /** SMS with a DLT-registered template, through a provider such as MSG91. */
    SMS,

    /** Push to the stockist app (Firebase Cloud Messaging). Not routed yet: the app registers no tokens. */
    PUSH,

    /** Email, for ops alerts. */
    EMAIL,
}

/** Who a message is for, as in the handover's notifications table. `USER` is anyone signing in (OTP). */
enum class Audience { CUSTOMER, BRAND, STOCKIST, OPS, USER }

/** NTF-03: the languages every template comes in. */
object Languages {
    /** The default, and the fallback when a template is missing in the asked language. */
    const val ENGLISH = "en"

    /** Every supported language code. */
    val SUPPORTED = setOf(ENGLISH, "hi", "mr")

    /** [code] when supported, otherwise English. */
    fun orDefault(code: String?): String = code?.takeIf { it in SUPPORTED } ?: ENGLISH
}

/**
 * A message ready for a provider.
 *
 * @property address a phone number in E.164 for WhatsApp and SMS, an email address for email
 * @property senderName the name the recipient sees as the sender (NTF-01: the brand's, for customers)
 * @property subject email subject; null for other channels
 * @property text the full text, small print included
 * @property providerTemplateId the provider's approved template (WhatsApp) or DLT template ID (SMS), if known
 * @property idempotencyKey the notification's ID, so a retried call is not sent twice by providers that support it
 */
data class OutgoingMessage(
    val address: String,
    val senderName: String,
    val subject: String?,
    val text: String,
    val providerTemplateId: String?,
    val idempotencyKey: String,
)

/** What a provider said when it accepted a message. */
data class ChannelReceipt(
    val provider: String,
    val providerMessageId: String,
)

/** A provider refused or could not be reached. The sender records [message] and retries or falls back. */
class ChannelFailure(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * One provider for one channel. Keep provider quirks inside the implementation; the rest of the module
 * only sees this interface.
 */
interface MessageChannel {
    /** The channel this provider serves. */
    val channel: Channel

    /** Short provider name stored with each message, e.g. `fake-whatsapp`. */
    val provider: String

    /**
     * Sends one message.
     *
     * @return the provider's receipt
     * @throws ChannelFailure when the provider refuses the message or can't be reached
     */
    fun send(message: OutgoingMessage): ChannelReceipt
}
