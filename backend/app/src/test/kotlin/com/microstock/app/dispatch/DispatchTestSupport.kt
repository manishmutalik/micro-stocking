// Helpers for dispatch and delivery integration tests: a paid storefront order on a seed brand, event
// delivery, stockist tokens, photos, and the ops view of an order's assignments.

package com.microstock.app.dispatch

import com.microstock.app.AppIntegrationTest
import com.microstock.dispatch.api.DispatchApi
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import com.microstock.shared.infrastructure.outbox.OutboxRelay
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import java.util.UUID

abstract class DispatchTestSupport : AppIntegrationTest() {
    @Autowired lateinit var relay: OutboxRelay

    @Autowired lateinit var dispatch: DispatchApi

    /** A paid order: its ID and tracking token. */
    data class PaidOrder(
        val orderId: String,
        val trackingToken: String,
    )

    /** Delivers every pending outbox event (the test profile turns the scheduled relay off). */
    fun relayEvents() {
        while (relay.relayBatch() > 0) continue
    }

    /** Places and pays a one-line storefront order for [slug] to a Baner address. */
    fun placePaidOrder(
        slug: String = "monsoon-mill",
        quantity: Int = 1,
        productIndex: Int = 0,
    ): PaidOrder {
        val customer = signInWithOtp(randomPhone(), "CUSTOMER")
        val sku = getJson("/api/v1/storefront/$slug", null)["products"][productIndex]["id"].asString()
        val cart = postJson("/api/v1/storefront/$slug/cart", """{"lines":[{"skuId":"$sku","quantity":$quantity}]}""", null)["id"].asString()
        val placed =
            postJson(
                "/api/v1/carts/$cart/checkout",
                """{"latitude":$BANER_LAT,"longitude":$BANER_LNG,"flat":"B-402","building":"Sai Heights, Baner Road"}""",
                customer,
            )
        postJson("/api/v1/payments/${placed["payment"]["id"].asString()}/demo-capture", """{"method":"UPI"}""", null)
        relayEvents()
        return PaidOrder(placed["orderId"].asString(), placed["trackingToken"].asString())
    }

    /** The order's status on its tracking page. */
    fun trackedStatus(order: PaidOrder): String = getJson("/api/v1/tracking/${order.trackingToken}", null)["status"].asString()

    /** Every assignment of the order, oldest first (ops view). */
    fun assignments(orderId: String): List<JsonNode> = getJson("/api/v1/assignments/$orderId", staffBearer()).toList()

    /** The order's live assignment (single-part orders). */
    fun liveAssignment(orderId: String): JsonNode = assignments(orderId).last { it["status"].asString() in setOf("ASSIGNED", "PACKED") }

    /** A bearer for a seeded stockist. */
    fun stockistBearer(stockist: String): String =
        "Bearer " +
            tokens.issue(AuthenticatedUser(UserId.new(), setOf(Role.STOCKIST), stockistId = StockistId(UUID.fromString(stockist)))).token

    /** Uploads a photo as [bearer] and returns its key. */
    fun photo(bearer: String): String {
        val result =
            mockMvc
                .multipart("/api/v1/stock-photos") {
                    file(MockMultipartFile("file", "pack.png", "image/png", PNG))
                    header("Authorization", bearer)
                }.andExpect { status { isCreated() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)["key"].asString()
    }

    /** POSTs JSON without expecting success, for checking refusals. */
    fun postRaw(
        path: String,
        body: String,
        bearer: String?,
        headers: Map<String, String> = emptyMap(),
    ): ResultActionsDsl =
        mockMvc.post(path) {
            contentType = MediaType.APPLICATION_JSON
            content = body
            bearer?.let { header("Authorization", it) }
            headers.forEach { (k, v) -> header(k, v) }
        }

    /** Packs the order's live part as its stockist; returns the packed view. */
    fun pack(orderId: String): JsonNode {
        val part = liveAssignment(orderId)
        val stockist = stockistBearer(part["stockistId"].asString())
        return postJson("/api/v1/packs/${part["id"].asString()}/packed", """{"photoKey":"${photo(stockist)}"}""", stockist)
    }

    /** Plans the slot as ops and returns the trip that carries [orderId], booked (with the test carrier if needed). */
    fun planAndBook(
        slotId: String,
        orderId: String,
    ): String {
        val ops = staffBearer()
        postJson("/api/v1/slots/$slotId/plan", "", ops)
        relayEvents()
        val tripId = tripFor(orderId)
        // DSP-06 may have given the trip to a carrier booked by hand; the test carrier is booked through ops then.
        val booked = mockMvc.get("/api/v1/trips/$tripId/booking") { header("Authorization", ops) }.andReturn().response
        if (booked.status != 200 || booked.contentAsString.isBlank()) {
            postJson("/api/v1/trips/$tripId/book", """{"carrierCode":"fake","reason":"Test booking"}""", ops)
            relayEvents()
        }
        return tripId
    }

    /** The trip carrying the order. */
    fun tripFor(orderId: String): String = tripsOf(orderId).single()

    /** Every trip carrying the order (from the dispatch API). */
    fun tripsOf(orderId: String): List<String> = dispatch.tripsForOrder(OrderId.parse(orderId)).map { it.value.toString() }

    companion object {
        const val BANER_LAT = 18.5622
        const val BANER_LNG = 73.7802
    }
}
