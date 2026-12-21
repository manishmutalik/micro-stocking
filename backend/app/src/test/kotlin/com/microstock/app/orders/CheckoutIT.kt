// Storefront checkout, the demo payment and the tracking page against the seed stores.
// Rules: ORD-02, ORD-04, ORD-05, ORD-06, ORD-07, INV-04, STF-05.

package com.microstock.app.orders

import com.microstock.app.AppIntegrationTest
import com.microstock.shared.infrastructure.outbox.OutboxRelay
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode

class CheckoutIT : AppIntegrationTest() {
    private fun newCart(slug: String = "monsoon-mill"): String {
        val products = getJson("/api/v1/storefront/$slug", null)["products"]
        val sku = products[0]["id"].asString()
        return postJson("/api/v1/storefront/$slug/cart", """{"lines":[{"skuId":"$sku","quantity":1}]}""", null)["id"].asString()
    }

    private fun checkoutBody(
        latitude: Double = BANER_LAT,
        longitude: Double = BANER_LNG,
    ) = """{"latitude":$latitude,"longitude":$longitude,"flat":"B-402","building":"Sai Heights, Baner Road"}"""

    @Autowired lateinit var relay: OutboxRelay

    /** Delivers every pending outbox event to its handlers (the test profile turns the scheduled relay off). */
    private fun relayEvents() {
        while (relay.relayBatch() > 0) continue
    }

    private fun track(token: String): JsonNode = getJson("/api/v1/tracking/$token", null)

    @Test
    fun `a customer verifies their phone, pays for an order and tracks it without signing in`() {
        val customer = signInWithOtp(randomPhone(), "CUSTOMER")
        val cart = newCart()
        val placed = postJson("/api/v1/carts/$cart/checkout", checkoutBody(), customer)

        // ORD-02: the order waits for its payment; INV-04: the stock is held meanwhile.
        assertThat(placed["payment"]["status"].asString()).isEqualTo("CREATED")
        assertThat(placed["holdExpiresAt"].isString).isTrue()
        val token = placed["trackingToken"].asString()
        assertThat(track(token)["status"].asString()).isEqualTo("PLACED")

        // Placing the same cart again returns the same order rather than charging twice.
        val again = postJson("/api/v1/carts/$cart/checkout", checkoutBody(), customer)
        assertThat(again["orderId"].asString()).isEqualTo(placed["orderId"].asString())

        postJson("/api/v1/payments/${placed["payment"]["id"].asString()}/demo-capture", """{"method":"UPI"}""", null)
        relayEvents()

        // STF-05: the tracking link needs no sign-in and shows the frozen totals (ORD-05).
        val page = track(token)
        assertThat(page["status"].asString()).isEqualTo("ASSIGNED") // dispatch confirms the stockist as soon as the payment lands
        assertThat(page["headline"].asString()).isEqualTo("Order confirmed")
        assertThat(page["totalPaise"].asLong()).isEqualTo(placed["totalPaise"].asLong())
        assertThat(page["paymentMethod"].asString()).isEqualTo("UPI")
        assertThat(texts(page["timeline"], "state")).contains("DONE", "CURRENT")
        assertThat(page["canChange"].asBoolean()).isTrue()

        // ORD-06: the brand keeps the customer's record, and the returning checkout knows the address.
        val saved = getJson("/api/v1/storefront/monsoon-mill/me", customer)
        assertThat(saved["address"]["flat"].asString()).isEqualTo("B-402")
    }

    @Test
    fun `ORD-04 an address outside every open area is refused before any payment`() {
        val customer = signInWithOtp(randomPhone(), "CUSTOMER")
        mockMvc
            .post("/api/v1/carts/${newCart()}/checkout") {
                contentType = MediaType.APPLICATION_JSON
                content = checkoutBody(latitude = 18.52, longitude = 73.92)
                header("Authorization", customer)
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value(org.hamcrest.Matchers.containsString("don't deliver")) }
            }
    }

    @Test
    fun `checkout needs a verified customer phone`() {
        mockMvc
            .post("/api/v1/carts/${newCart()}/checkout") {
                contentType = MediaType.APPLICATION_JSON
                content = checkoutBody()
            }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `ORD-07 an issue on a paid order goes to ops review, and an unknown tracking link is not found`() {
        val customer = signInWithOtp(randomPhone(), "CUSTOMER")
        val placed = postJson("/api/v1/carts/${newCart("saffron-hearth")}/checkout", checkoutBody(), customer)
        val token = placed["trackingToken"].asString()
        postJson("/api/v1/payments/${placed["payment"]["id"].asString()}/demo-capture", """{"method":"CARD"}""", null)
        relayEvents()

        assertThat(track(token)["status"].asString()).isEqualTo("ASSIGNED")
        val result =
            mockMvc
                .multipart("/api/v1/tracking/$token/issues") {
                    param("kind", "MISSING")
                    param("note", "The ghee jar wasn't in the bag")
                }.andExpect { status { isOk() } }
                .andReturn()
        val issues = objectMapper.readTree(result.response.contentAsString)["issues"]
        assertThat(issues.size()).isEqualTo(1)
        assertThat(issues[0]["resolution"].asString()).isEqualTo("OPS_REVIEW")

        mockMvc.get("/api/v1/tracking/not-a-real-token").andExpect { status { isNotFound() } }
    }

    private companion object {
        const val BANER_LAT = 18.5622
        const val BANER_LNG = 73.7802
    }
}
