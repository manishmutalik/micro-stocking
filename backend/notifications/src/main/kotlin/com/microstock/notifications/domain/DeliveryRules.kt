// The rules for who sends a message, in which language, over which channel, and when to try again.
// Module: notifications (module 8). Rules: NTF-01, NTF-02, NTF-03, NTF-04.

package com.microstock.notifications.domain

import java.time.Duration
import java.time.Instant

/** NTF-01: the sender name and full text of a message. */
object SenderRules {
    /**
     * The name the recipient sees: the brand's for customer messages, the network's for everyone else.
     *
     * @param brandName the brand the message is about, when there is one
     */
    fun senderName(
        audience: Audience,
        brandName: String?,
        networkName: String,
    ): String = if (audience == Audience.CUSTOMER && brandName != null) brandName else networkName

    /**
     * The text as sent: the body, then the small print on its own line. NTF-01: a customer message always
     * opens with the brand's name, even if a template was edited to drop it.
     */
    fun fullText(
        audience: Audience,
        brandName: String?,
        body: String,
        smallPrint: String?,
    ): String {
        val opening =
            if (audience == Audience.CUSTOMER && brandName != null && !body.startsWith(brandName)) "$brandName: $body" else body
        return if (smallPrint.isNullOrBlank()) opening else "$opening\n\n$smallPrint"
    }
}

/**
 * NTF-02 / NTF-03: how a recipient is reached.
 *
 * @property whatsapp the recipient accepts WhatsApp messages
 * @property sms the recipient accepts SMS
 */
data class ChannelChoice(
    val whatsapp: Boolean = true,
    val sms: Boolean = true,
) {
    /**
     * The channels to try for [audience], in order. Phone audiences get WhatsApp first and SMS as the
     * fallback (NTF-02); ops get email; sign-in codes go by SMS only (DLT templates).
     */
    fun chain(audience: Audience): List<Channel> =
        when (audience) {
            Audience.OPS -> listOf(Channel.EMAIL)
            Audience.USER -> listOf(Channel.SMS)
            else -> listOfNotNull(Channel.WHATSAPP.takeIf { whatsapp }, Channel.SMS.takeIf { sms })
        }
}

/** NTF-02: what to do after a channel failed. */
object FallbackRules {
    /** The channel to fall back to after [failed], given the recipient's [chain], or null. */
    fun fallbackAfter(
        failed: Channel,
        chain: List<Channel>,
    ): Channel? = if (failed == Channel.WHATSAPP && Channel.SMS in chain) Channel.SMS else null
}

/** NTF-04: when to try a failed send again. */
object RetryRules {
    /**
     * When to try again after [attempts] tries, or null when the message has had `notifications.maxAttempts`
     * tries and is marked failed. The wait grows with each try: `notifications.retryMinutes` × tries.
     */
    fun nextAttempt(
        attempts: Int,
        maxAttempts: Int,
        retryMinutes: Int,
        now: Instant,
    ): Instant? = if (attempts >= maxAttempts) null else now.plus(Duration.ofMinutes(retryMinutes.toLong() * attempts))
}

/** NTF-03: the language a recipient gets. */
object LanguageRules {
    /**
     * Stockists get the language chosen on their profile; brand team members the one in their
     * preferences; everyone else English for now (the Storefront doesn't ask customers yet).
     */
    fun languageFor(
        audience: Audience,
        profileLanguage: String?,
        preferredLanguage: String?,
    ): String =
        when (audience) {
            Audience.STOCKIST -> Languages.orDefault(profileLanguage)
            Audience.BRAND -> Languages.orDefault(preferredLanguage)
            else -> Languages.ENGLISH
        }
}
