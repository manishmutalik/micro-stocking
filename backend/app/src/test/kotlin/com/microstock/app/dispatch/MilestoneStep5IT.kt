// Step 5 milestone: a paid order is assigned, packed and marked picked up, then delivered.
// Rules: DSP-01, DSP-04, DLV-01, DLV-02, INV-01, STK-01, ORD-06.

package com.microstock.app.dispatch

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MilestoneStep5IT : DispatchTestSupport() {
    @Test
    fun `DSP-01 a paid order is assigned, packed, booked, handed over and delivered`() {
        val order = placePaidOrder()

        // DSP-01: paying confirms the stockist chosen at checkout, with the score kept for ops.
        assertThat(trackedStatus(order)).isEqualTo("ASSIGNED")
        val part = liveAssignment(order.orderId)
        assertThat(part["status"].asString()).isEqualTo("ASSIGNED")
        assertThat(part["scoreBreakdown"]["distance"].isNumber).isTrue()
        val stockistId = part["stockistId"].asString()
        val stockist = stockistBearer(stockistId)

        // INV-01: no pack photo, no packing.
        postRaw("/api/v1/packs/${part["id"].asString()}/packed", """{"photoKey":null}""", stockist).andExpect { status { isBadRequest() } }
        val packed =
            postJson(
                "/api/v1/packs/${part["id"].asString()}/packed",
                """{"photoKey":"${photo(stockist)}"}""",
                stockist,
            )
        assertThat(packed["status"].asString()).isEqualTo("PACKED")
        // The packed order stays on the stockist's pick list for its slot's day.
        val day = packed["packDeadline"].asString().take(10)
        val pickList = getJson("/api/v1/stockists/$stockistId/pick-list?date=$day", stockist)
        assertThat(texts(pickList, "assignmentId")).contains(part["id"].asString())
        // STK-01: packing again (a retried offline submit) changes nothing.
        assertThat(postJson("/api/v1/packs/${part["id"].asString()}/packed", """{"photoKey":"x"}""", stockist)["status"].asString())
            .isEqualTo("PACKED")
        relayEvents()
        assertThat(trackedStatus(order)).isEqualTo("PACKED")

        // DSP-04: planning the slot puts the order on a trip; DLV-01 books it.
        val tripId = planAndBook(packed["slotId"].asString(), order.orderId)
        val pickups = getJson("/api/v1/stockists/$stockistId/pickups?date=$day", stockist)
        val pickup = pickups.toList().firstOrNull { it["tripId"].asString() == tripId }
        if (pickup != null) assertThat(pickup["qrText"].asString()).startsWith("microstock:trip:")

        // The stockist hands the packs to the rider with a photo: the order is picked up.
        postRaw("/api/v1/trips/$tripId/handover", """{"photoKey":null}""", stockist).andExpect { status { isBadRequest() } }
        postJson("/api/v1/trips/$tripId/handover", """{"photoKey":"${photo(stockist)}"}""", stockist)
        relayEvents()
        assertThat(trackedStatus(order)).isEqualTo("PICKED_UP")

        // DLV-02: the carrier's DELIVERED event needs the rider's photo; with it, the order is delivered.
        val ops = staffBearer()
        val noProof = postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId","status":"DELIVERED","withPhoto":false}""", ops)
        assertThat(noProof["outcome"].asString()).isEqualTo("REJECTED_NO_PROOF")
        val delivered = postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId","status":"DELIVERED"}""", ops)
        assertThat(delivered["outcome"].asString()).isEqualTo("APPLIED")
        relayEvents()
        assertThat(trackedStatus(order)).isEqualTo("DELIVERED")
    }
}
