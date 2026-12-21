// Unit tests for the notification rules NTF-01 to NTF-04 and the template renderer.

package com.microstock.notifications.domain

import com.microstock.notifications.NotificationsProperties
import com.microstock.notifications.infrastructure.FakeChannelOutbox
import com.microstock.notifications.infrastructure.FakeMessageChannel
import com.microstock.shared.api.errors.ValidationException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class NotificationRulesTest {
    private val network = "Micro Stockist"

    @Test
    fun `NTF-01 customer messages are sent in the brand's name and open with it`() {
        assertThat(SenderRules.senderName(Audience.CUSTOMER, "Monsoon Mill", network)).isEqualTo("Monsoon Mill")
        assertThat(SenderRules.senderName(Audience.STOCKIST, "Monsoon Mill", network)).isEqualTo(network)
        assertThat(SenderRules.senderName(Audience.BRAND, "Monsoon Mill", network)).isEqualTo(network)

        val text = SenderRules.fullText(Audience.CUSTOMER, "Monsoon Mill", "Your order is confirmed.", "Delivered by $network")
        assertThat(text).startsWith("Monsoon Mill: Your order is confirmed.")
        // The network's name appears only in the small print, on its own last line.
        assertThat(text.lines().dropLast(1).joinToString("\n")).doesNotContain(network)
        assertThat(text.lines().last()).isEqualTo("Delivered by $network")
    }

    @Test
    fun `NTF-01 an edited customer template must start with the brand's name and keep the network to the small print`() {
        val allowed = setOf("brandName", "orderCode", "trackingUrl")
        TemplateRules.checkEdit("order_paid.customer", "{{brandName}}: order {{orderCode}} is in. {{trackingUrl}}", null, allowed, network)
        assertThatThrownBy { TemplateRules.checkEdit("order_paid.customer", "Order {{orderCode}} is in", null, allowed, network) }
            .isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("{{brandName}}")
        assertThatThrownBy { TemplateRules.checkEdit("order_paid.customer", "{{brandName}} via Micro Stockist", null, allowed, network) }
            .isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("small print")
        assertThatThrownBy { TemplateRules.checkEdit("order_paid.brand", "Order {{orderCode}} for {{phone}}", null, allowed, network) }
            .isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("{{phone}}")
        // Brand and stockist messages may name the network.
        TemplateRules.checkEdit("order_paid.brand", "Micro Stockist: new order {{orderCode}}", null, allowed, network)
    }

    @Test
    fun `NTF-02 phone recipients get WhatsApp first and SMS as the fallback`() {
        assertThat(ChannelChoice().chain(Audience.CUSTOMER)).containsExactly(Channel.WHATSAPP, Channel.SMS)
        assertThat(ChannelChoice(whatsapp = false).chain(Audience.STOCKIST)).containsExactly(Channel.SMS)
        assertThat(ChannelChoice().chain(Audience.OPS)).containsExactly(Channel.EMAIL)
        assertThat(ChannelChoice().chain(Audience.USER)).containsExactly(Channel.SMS)

        assertThat(FallbackRules.fallbackAfter(Channel.WHATSAPP, listOf(Channel.WHATSAPP, Channel.SMS))).isEqualTo(Channel.SMS)
        assertThat(FallbackRules.fallbackAfter(Channel.WHATSAPP, listOf(Channel.WHATSAPP))).isNull()
        assertThat(FallbackRules.fallbackAfter(Channel.SMS, listOf(Channel.WHATSAPP, Channel.SMS))).isNull()
        assertThat(FallbackRules.fallbackAfter(Channel.EMAIL, listOf(Channel.EMAIL))).isNull()
    }

    @Test
    fun `NTF-03 stockists get their profile language, brand users their chosen one, unknown codes English`() {
        assertThat(LanguageRules.languageFor(Audience.STOCKIST, "mr", "hi")).isEqualTo("mr")
        assertThat(LanguageRules.languageFor(Audience.STOCKIST, "xx", null)).isEqualTo("en")
        assertThat(LanguageRules.languageFor(Audience.BRAND, null, "hi")).isEqualTo("hi")
        assertThat(LanguageRules.languageFor(Audience.BRAND, null, null)).isEqualTo("en")
        assertThat(LanguageRules.languageFor(Audience.CUSTOMER, null, null)).isEqualTo("en")
        assertThat(Languages.SUPPORTED).containsExactlyInAnyOrder("en", "hi", "mr")
    }

    @Test
    fun `NTF-04 a failed send is retried later, waiting longer each time, until the last try`() {
        val now = Instant.parse("2026-12-21T10:00:00Z")
        assertThat(
            RetryRules.nextAttempt(attempts = 1, maxAttempts = 3, retryMinutes = 2, now = now),
        ).isEqualTo(now.plus(Duration.ofMinutes(2)))
        assertThat(
            RetryRules.nextAttempt(attempts = 2, maxAttempts = 3, retryMinutes = 2, now = now),
        ).isEqualTo(now.plus(Duration.ofMinutes(4)))
        assertThat(RetryRules.nextAttempt(attempts = 3, maxAttempts = 3, retryMinutes = 2, now = now)).isNull()
    }

    @Test
    fun `templates are filled in, and a missing value stops the message`() {
        assertThat(
            TemplateRenderer.render(
                "{{brandName}}: order {{ orderCode }}",
                mapOf(
                    "brandName" to "Monsoon Mill",
                    "orderCode" to "#4F2A9C",
                ),
            ),
        ).isEqualTo("Monsoon Mill: order #4F2A9C")
        assertThat(TemplateRenderer.placeholders("{{a}} {{b}} {{a}}")).containsExactly("a", "b")
        assertThatThrownBy { TemplateRenderer.render("{{brandName}} {{orderCode}}", mapOf("brandName" to "x")) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("orderCode")
        assertThat(Template.audienceOf("batch_near_expiry.stockist")).isEqualTo(Audience.STOCKIST)
    }

    @Test
    fun `NTF-04 the fake providers can be made to fail, to exercise retries and the fallback`() {
        val outbox = FakeChannelOutbox(NotificationsProperties())
        val whatsapp = FakeMessageChannel(Channel.WHATSAPP, outbox)
        val message = OutgoingMessage("+919800000001", "Monsoon Mill", null, "Hello", null, "k1")
        outbox.failNext(Channel.WHATSAPP, 1)
        assertThatThrownBy { whatsapp.send(message) }.isInstanceOf(ChannelFailure::class.java)
        assertThat(whatsapp.send(message).provider).isEqualTo("fake-whatsapp")
        assertThat(outbox.deliveries()).hasSize(1)
        outbox.setDown(Channel.WHATSAPP, true)
        assertThatThrownBy { whatsapp.send(message) }.isInstanceOf(ChannelFailure::class.java)
    }

    @Test
    fun `NTF-03 every message has seeded templates in English, Hindi and Marathi that use only its own values`() {
        val sql = requireNotNull(javaClass.getResource("/db/migration/notifications/V1__templates_messages_preferences.sql")).readText()
        val rows =
            Regex(
                """^\s*\('([a-z_.]+)', (?:NULL|'[A-Z]+'), '([a-z]{2})', (.*?)\)[,;]\s*$""",
                setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL),
            ).findAll(sql.substringAfter("VALUES"))
                .map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
                .toList()
        assertThat(rows.map { it.first }.toSet()).isEqualTo(MessageCatalog.PLACEHOLDERS.keys)
        rows.forEach { (key, _, text) ->
            assertThat(MessageCatalog.placeholdersOf(key)).describedAs(key).containsAll(TemplateRenderer.placeholders(text))
        }
        MessageCatalog.PLACEHOLDERS.keys.filter { Template.audienceOf(it) != Audience.OPS }.forEach { key ->
            assertThat(rows.filter { it.first == key }.map { it.second }).describedAs(key).containsExactlyInAnyOrder("en", "hi", "mr")
        }
        // NTF-01: every customer template opens with the brand's name.
        rows.filter { it.first.endsWith(".customer") }.forEach { assertThat(it.third).startsWith("NULL, '{{brandName}}") }
    }
}
