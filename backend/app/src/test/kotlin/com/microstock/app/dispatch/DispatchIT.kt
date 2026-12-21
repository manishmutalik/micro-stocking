// Dispatch and delivery rules against the whole backend: reassignment, overrides, suspension, carrier
// webhooks, failed deliveries, the ops exceptions inbox, area opening and ops cancellations.
// Rules: DSP-01, DSP-03, DSP-07, DLV-03, DLV-04, OPS-01, OPS-03, IDN-02, IDN-03, ORD-07.

package com.microstock.app.dispatch

import com.microstock.delivery.infrastructure.FakeCarrierAdapter
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put

class DispatchIT : DispatchTestSupport() {
    @Autowired lateinit var fake: FakeCarrierAdapter

    private val city = PunePilotSeed.CITY_PUNE

    @Test
    fun `DSP-03 a stockist who can't fulfil hands the order to the next one`() {
        val order = placePaidOrder()
        val first = liveAssignment(order.orderId)
        val firstStockist = first["stockistId"].asString()
        postJson("/api/v1/packs/${first["id"].asString()}/cant-fulfil", """{"reason":"Jar broken"}""", stockistBearer(firstStockist))
        relayEvents()

        val history = assignments(order.orderId)
        assertThat(history.first()["status"].asString()).isEqualTo("REASSIGNED")
        val next = liveAssignment(order.orderId)
        assertThat(next["stockistId"].asString()).isNotEqualTo(firstStockist)
        assertThat(trackedStatus(order)).isEqualTo("ASSIGNED")
        // The old stockist can no longer pack it.
        postRaw("/api/v1/packs/${first["id"].asString()}/packed", """{"photoKey":"x"}""", stockistBearer(firstStockist))
            .andExpect { status { isConflict() } }
    }

    @Test
    fun `OPS-01 ops can move an order to another stockist only with a reason`() {
        val order = placePaidOrder()
        val current = liveAssignment(order.orderId)["stockistId"].asString()
        val ops = staffBearer()
        // The picker lists the city's stockists who can take orders.
        val others = texts(getJson("/api/v1/dispatch/stockists?cityId=$city", ops), "id").filter { it != current }
        assertThat(others).isNotEmpty()
        postRaw("/api/v1/assignments/${order.orderId}/override", """{"stockistId":"${others[0]}","reason":""}""", ops)
            .andExpect { status { isBadRequest() } }
        // IDN-03: a stockist can't reassign orders.
        postRaw(
            "/api/v1/assignments/${order.orderId}/override",
            """{"stockistId":"${others[0]}","reason":"Closer"}""",
            stockistBearer(current),
        ).andExpect { status { isForbidden() } }
        // The stock moves with the order, so only a stockist holding it can take it (others answer INSUFFICIENT_STOCK).
        val other =
            others.first { candidate ->
                postRaw(
                    "/api/v1/assignments/${order.orderId}/override",
                    """{"stockistId":"$candidate","reason":"Stockist asked for help"}""",
                    ops,
                ).andReturn()
                    .response.status == 200
            }
        val moved = liveAssignment(order.orderId)
        assertThat(moved["stockistId"].asString()).isEqualTo(other)
        assertThat(moved["reason"].asString()).contains("Stockist asked for help")
    }

    @Test
    fun `IDN-02 a suspended stockist gets no new orders and their open ones move on`() {
        val ops = staffBearer()
        val order = placePaidOrder()
        val suspended = liveAssignment(order.orderId)["stockistId"].asString()
        mockSuspend(suspended, "SUSPEND", ops)
        try {
            relayEvents()
            assertThat(liveAssignment(order.orderId)["stockistId"].asString()).isNotEqualTo(suspended)
            repeat(2) {
                val another = placePaidOrder()
                assertThat(liveAssignment(another.orderId)["stockistId"].asString()).isNotEqualTo(suspended)
            }
        } finally {
            mockSuspend(suspended, "REACTIVATE", ops)
            relayEvents()
        }
    }

    private fun mockSuspend(
        stockistId: String,
        decision: String,
        ops: String,
    ) {
        patchJson("/api/v1/stockists/$stockistId/verification", """{"decision":"$decision","reason":"Dispatch test"}""", ops)
    }

    @Test
    fun `DLV-03 a repeated carrier event changes nothing and an unsigned one is refused`() {
        val order = placePaidOrder()
        val packed = pack(order.orderId)
        relayEvents()
        val tripId = planAndBook(packed["slotId"].asString(), order.orderId)
        val booking = getJson("/api/v1/trips/$tripId/booking", staffBearer())
        assertThat(booking["carrierCode"].asString()).isEqualTo("fake")

        val payload = """{"eventId":"evt-${order.orderId}","bookingId":"${booking["externalId"].asString()}","status":"PICKED_UP"}"""
        val signed = mapOf(FakeCarrierAdapter.SIGNATURE_HEADER to fake.sign(payload))
        val first = postRaw("/api/v1/carriers/fake/webhook", payload, null, signed).andReturn().response
        assertThat(first.contentAsString).contains("APPLIED")
        val again = postRaw("/api/v1/carriers/fake/webhook", payload, null, signed).andReturn().response
        assertThat(again.contentAsString).contains("DUPLICATE")
        postRaw("/api/v1/carriers/fake/webhook", payload, null, mapOf(FakeCarrierAdapter.SIGNATURE_HEADER to "bad"))
            .andExpect { status { isUnauthorized() } }
        relayEvents()
        assertThat(trackedStatus(order)).isEqualTo("PICKED_UP")
    }

    @Test
    fun `DLV-04 a failed delivery lands in the exceptions inbox and ops close it with the cause`() {
        val order = placePaidOrder()
        val packed = pack(order.orderId)
        relayEvents()
        val tripId = planAndBook(packed["slotId"].asString(), order.orderId)
        assertThat(getJson("/api/v1/trips/$tripId/booking", staffBearer())["carrierCode"].asString()).isEqualTo("fake")
        val ops = staffBearer()
        postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId","status":"PICKED_UP"}""", ops)
        postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId","status":"FAILED","failureCause":"CUSTOMER_UNAVAILABLE"}""", ops)
        relayEvents()
        assertThat(trackedStatus(order)).isEqualTo("FAILED_DELIVERY")

        // OPS-03: the inbox shows the failure with a suggested fix.
        val inbox = getJson("/api/v1/exceptions?cityId=$city", ops)
        val entry =
            inbox["open"].toList().first {
                it["orderId"]?.asString() == order.orderId && it["kind"].asString() == "DELIVERY_FAILED"
            }
        assertThat(entry["suggestedLabel"].asString()).isNotBlank()
        // IDN-03: only ops see the inbox.
        mockMvc
            .get(
                "/api/v1/exceptions?cityId=$city",
            ) { header("Authorization", stockistBearer(PunePilotSeed.STOCKIST_1.value.toString())) }
            .andExpect { status { isForbidden() } }

        val failureId = entry["referenceId"].asString()
        postRaw("/api/v1/failed-deliveries/$failureId/resolve", """{"cause":"CUSTOMER_UNAVAILABLE","note":""}""", ops)
            .andExpect { status { isBadRequest() } }
        postJson(
            "/api/v1/failed-deliveries/$failureId/resolve",
            """{"cause":"CUSTOMER_UNAVAILABLE","note":"Customer will collect tomorrow"}""",
            ops,
        )
        val after = getJson("/api/v1/exceptions?cityId=$city", ops)
        assertThat(texts(after["open"], "id")).doesNotContain(entry["id"].asString())
        assertThat(texts(after["resolved"], "id")).contains(entry["id"].asString())
    }

    @Test
    fun `OPS-03 an exception is resolved only with a reason`() {
        val ops = staffBearer()
        val order = placePaidOrder()
        // ORD-07: an issue that needs a person becomes a customer issue in the inbox.
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .multipart("/api/v1/tracking/${order.trackingToken}/issues")
                    .param("kind", "MISSING")
                    .param("note", "Half the order is missing"),
            ).andReturn()
        val entry =
            getJson("/api/v1/exceptions?cityId=$city", ops)["open"].toList().firstOrNull {
                it["orderId"]?.asString() ==
                    order.orderId
            }!!
        postRaw("/api/v1/exceptions/${entry["id"].asString()}/resolve", """{"reason":""}""", ops).andExpect { status { isBadRequest() } }
        postJson("/api/v1/exceptions/${entry["id"].asString()}/resolve", """{"reason":"Called the customer"}""", ops)
        assertThat(getJson("/api/v1/exceptions/${entry["id"].asString()}", ops)["status"].asString()).isEqualTo("RESOLVED")
    }

    @Test
    fun `ORD-07 ops cancel a paid order with a reason, which frees its stockist`() {
        val ops = staffBearer()
        val order = placePaidOrder()
        postRaw("/api/v1/orders/${order.orderId}/cancel", """{"reason":""}""", ops).andExpect { status { isBadRequest() } }
        val result = postJson("/api/v1/orders/${order.orderId}/cancel", """{"reason":"Customer called to cancel"}""", ops)
        assertThat(result["refundedPaise"].asLong()).isPositive()
        relayEvents()
        assertThat(assignments(order.orderId).map { it["status"].asString() }).containsOnly("CANCELLED")
    }

    @Test
    fun `DSP-07 an area can't open without enough brand commitments and a stockist`() {
        val ops = staffBearer()
        val boundary =
            listOf(18.60 to 73.90, 18.60 to 73.92, 18.62 to 73.92, 18.62 to 73.90)
                .joinToString(",", "[", "]") { (lat, lng) -> """{"latitude":$lat,"longitude":$lng}""" }
        val area =
            postJson("/api/v1/areas", """{"cityId":"$city","name":"Test Kharadi","boundary":$boundary,"reason":"Expansion test"}""", ops)
        assertThat(area["status"].asString()).isEqualTo("PLANNED")
        val id = area["id"].asString()
        listOf(PunePilotSeed.BRAND_SAFFRON_HEARTH, PunePilotSeed.BRAND_MONSOON_MILL, PunePilotSeed.BRAND_LITTLE_GHEE_FARM).forEach {
            postJson("/api/v1/areas/$id/commitments", """{"brandId":"${it.value}","ordersPerMonth":1000,"reason":"Signed"}""", ops)
        }
        val refused =
            mockMvc
                .perform(
                    org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/v1/areas/$id")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"status":"OPEN","reason":"Launch"}""")
                        .header("Authorization", ops),
                ).andReturn()
                .response
        assertThat(refused.status).isEqualTo(409)
        assertThat(refused.contentAsString).contains("AREA_NOT_READY").contains("stockist")
    }

    @Test
    fun `DSP-01 a stockist sets their availability and only they or ops can`() {
        val asha = PunePilotSeed.STOCKIST_1.value.toString()
        val bearer = stockistBearer(asha)
        val before = getJson("/api/v1/stockists/$asha/availability", bearer)
        val days =
            java.time.DayOfWeek.entries
                .joinToString(",") { "\"$it\"" }
        val body = """{"days":[$days],"packFrom":"00:00","packUntil":"23:59","maxOrdersPerSlot":12}"""
        val saved =
            mockMvc
                .put("/api/v1/stockists/$asha/availability") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    header("Authorization", bearer)
                }.andExpect { status { isOk() } }
                .andReturn()
        assertThat(objectMapper.readTree(saved.response.contentAsString)["maxOrdersPerSlot"].asInt()).isEqualTo(12)
        assertThat(before["stockistId"].asString()).isEqualTo(asha)
        mockMvc
            .put("/api/v1/stockists/$asha/availability") {
                contentType = MediaType.APPLICATION_JSON
                content = body
                header("Authorization", stockistBearer(PunePilotSeed.STOCKIST_2.value.toString()))
            }.andExpect { status { isNotFound() } }
    }
}
