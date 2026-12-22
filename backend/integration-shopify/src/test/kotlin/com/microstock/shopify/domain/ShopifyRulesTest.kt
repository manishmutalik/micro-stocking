// Unit tests for the Shopify integration's pure rules: SHP-01 (signatures), SHP-03 (screening), SHP-04 (buffer).

package com.microstock.shopify.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

class ShopifyRulesTest {
    private val secret = "shpss_test"

    @Test
    fun `SHP-01 only a body signed with the app secret is trusted`() {
        val body = """{"id":5512345}""".toByteArray()
        val signature = WebhookSignature.sign(body, secret)
        assertThat(WebhookSignature.verify(body, signature, secret)).isTrue()
        assertThat(WebhookSignature.verify("""{"id":5512346}""".toByteArray(), signature, secret)).isFalse()
        assertThat(WebhookSignature.verify(body, signature, "other-secret")).isFalse()
        assertThat(WebhookSignature.verify(body, null, secret)).isFalse()
        // No secret configured: nothing is trusted, not even an "empty" signature.
        assertThat(WebhookSignature.verify(body, signature, "")).isFalse()
        // Known value: HMAC-SHA256("hello", "key"), base64.
        assertThat(WebhookSignature.sign("hello".toByteArray(), "key")).isEqualTo("kwezuRXvtRcf8U2MtV+8x5jGwO8UVtZt7RpqpyOli3s=")
    }

    @Test
    fun `store addresses must be myshopify domains`() {
        assertThat(ShopDomain.normalise(" Little-Ghee-Farm.myshopify.com ")).isEqualTo("little-ghee-farm.myshopify.com")
        assertThat(ShopDomain.normalise("evil.com")).isNull()
        assertThat(ShopDomain.normalise("x.myshopify.com.evil.com")).isNull()
        assertThat(ShopDomain.normalise("https://a.myshopify.com")).isNull()
    }

    @Test
    fun `connection codes survive how people type them`() {
        val code = LinkCode.generate()
        assertThat(code).matches("MS-[A-Z2-9]{4}-[A-Z2-9]{4}")
        assertThat(LinkCode.normalise(code.lowercase().replace("-", " "))).isEqualTo(code)
        assertThat(LinkCode.normalise("MS-7KQ2-XH4P")).isEqualTo("MS-7KQ2-XH4P")
        assertThat(LinkCode.normalise("7kq2xh4p")).isEqualTo("MS-7KQ2-XH4P")
        assertThat(LinkCode.normalise("MS-0000-1111")).isNull() // 0 and 1 are never used
        assertThat(LinkCode.normalise("short")).isNull()
    }

    @Test
    fun `Indian mobile numbers in any format become E164`() {
        assertThat(IndianPhone.normalise("98100 00003")).isEqualTo("+919810000003")
        assertThat(IndianPhone.normalise("+91 98100-00003")).isEqualTo("+919810000003")
        assertThat(IndianPhone.normalise("09810000003")).isEqualTo("+919810000003")
        assertThat(IndianPhone.normalise("020 2567 1234")).isNull() // a landline can't take the rider's call reliably
        assertThat(IndianPhone.normalise("+1 415 555 0100")).isNull()
        assertThat(IndianPhone.normalise(null)).isNull()
    }

    @Test
    fun `SHP-04 Shopify shows available stock minus the buffer, never below zero`() {
        assertThat(StockRules.quantityToPush(12, 0)).isEqualTo(12)
        assertThat(StockRules.quantityToPush(12, 2)).isEqualTo(10)
        assertThat(StockRules.quantityToPush(1, 2)).isEqualTo(0)
        assertThat(StockRules.quantityToPush(5, -3)).isEqualTo(5)
    }

    @Test
    fun `failed writes wait longer each time and stop after the last try`() {
        assertThat(SyncRetry.delayMinutes(attempts = 1, maxAttempts = 5, retryMinutes = 2)).isEqualTo(2)
        assertThat(SyncRetry.delayMinutes(attempts = 3, maxAttempts = 5, retryMinutes = 2)).isEqualTo(6)
        assertThat(SyncRetry.delayMinutes(attempts = 5, maxAttempts = 5, retryMinutes = 2)).isNull()
    }

    @Test
    fun `Shopify money strings become paise`() {
        assertThat(ShopifyMoney.paise("1099.00")).isEqualTo(109_900)
        assertThat(ShopifyMoney.paise("49.5")).isEqualTo(4_950)
        assertThat(ShopifyMoney.paise("0")).isEqualTo(0)
        assertThat(ShopifyMoney.paise("10.005")).isNull()
        assertThat(ShopifyMoney.paise("-1.00")).isNull()
        assertThat(ShopifyMoney.paise("abc")).isNull()
    }

    private val ghee500 = UUID.randomUUID()
    private val jaggery = UUID.randomUUID()
    private val map = mapOf("101" to ghee500, "102" to jaggery)

    private fun order(
        financial: String = "paid",
        currency: String = "INR",
        lines: List<ShopifyLine> = listOf(ShopifyLine("101", "A2 Cow Ghee · 500 ml", 2, 109_900, true)),
        address: ShopifyAddress? =
            ShopifyAddress("Asha", "Sai Heights, Baner Road", "B-402", "Pune", "411045", "IN", "9876543210", 18.559, 73.786),
        phone: String? = null,
        shipping: List<String> = emptyList(),
    ) = ShopifyOrder("5512345", "#1042", financial, false, currency, "777", null, phone, address, lines, shipping, null)

    @Test
    fun `SHP-03 a paid order with every line matched is accepted whole`() {
        val withGift =
            order(
                lines =
                    order().lines + ShopifyLine("102", "Jaggery Powder", 1, 13_000, true) + ShopifyLine(null, "Tip", 1, 5_000, false),
            )
        val accepted = OrderScreening.screen(withGift, map) as Screening.Accept
        assertThat(accepted.phone).isEqualTo("+919876543210")
        assertThat(accepted.lines).containsExactly(AcceptedLine(ghee500, 2, 109_900), AcceptedLine(jaggery, 1, 13_000))
        assertThat(accepted.express).isFalse()
        assertThat(
            (OrderScreening.screen(order(shipping = listOf(OrderScreening.EXPRESS_RATE_CODE)), map) as Screening.Accept).express,
        ).isTrue()
    }

    @Test
    fun `SHP-03 one unmatched line leaves the whole order to the brand`() {
        val mixed = order(lines = order().lines + ShopifyLine("999", "Gift wrap", 1, 4_900, true))
        val skip = OrderScreening.screen(mixed, map) as Screening.Skip
        assertThat(skip.reason).isEqualTo(SkipReason.UNMAPPED_ITEM)
        assertThat(skip.detail).isEqualTo("Gift wrap")
    }

    @Test
    fun `orders the network can't take say why`() {
        fun reason(o: ShopifyOrder) = (OrderScreening.screen(o, map) as Screening.Skip).reason
        assertThat(reason(order(financial = "pending"))).isEqualTo(SkipReason.NOT_PAID) // ORD-02: prepaid only (COD stays with the brand)
        assertThat(reason(order(currency = "USD"))).isEqualTo(SkipReason.NOT_RUPEES)
        assertThat(reason(order(address = null))).isEqualTo(SkipReason.NO_ADDRESS)
        assertThat(reason(order(address = order().shippingAddress!!.copy(latitude = null)))).isEqualTo(SkipReason.NO_MAP_LOCATION)
        assertThat(reason(order(address = order().shippingAddress!!.copy(countryCode = "AE")))).isEqualTo(SkipReason.NOT_INDIA)
        assertThat(reason(order(address = order().shippingAddress!!.copy(phone = null)))).isEqualTo(SkipReason.NO_PHONE)
        // The order's own phone stands in when the address has none.
        assertThat(OrderScreening.screen(order(address = order().shippingAddress!!.copy(phone = null), phone = "+919876543210"), map))
            .isInstanceOf(Screening.Accept::class.java)
        assertThat(reason(order(lines = listOf(ShopifyLine("101", "Ghee", 1, 0, true))))).isEqualTo(SkipReason.BAD_PRICE)
        assertThat(reason(order(lines = listOf(ShopifyLine(null, "Gift card", 1, 50_000, false))))).isEqualTo(SkipReason.NOTHING_TO_SHIP)
    }
}
