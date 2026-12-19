// Build step 3 milestone: "stock sent by a brand is scanned in and shows correctly by batch", end to end
// on seed data, exactly as the brand portal (B3) and the stockist app (K2) do it.
// Rules: INV-01, INV-02, INV-06, BRP-03, IDN-03.

package com.microstock.app.inventory

import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MilestoneStep3IT : InventoryTestSupport() {
    @Test
    fun `Saffron Hearth sends stock to Ramesh, he scans it in, and the brand sees it by batch`() {
        // Nikhil (Saffron Hearth's admin) signs in to the brand portal with the seeded phone.
        val brand = signInWithOtp("9810000001", "BRAND")
        val brandId = PunePilotSeed.BRAND_SAFFRON_HEARTH.toString()
        val sku = getJson("/api/v1/brands/$brandId/skus", brand).first { it["name"].asString() == "Kokum Candy" }
        val ramesh = PunePilotSeed.STOCKIST_2
        val before = getJson("/api/v1/brands/$brandId/stock", brand)["skus"].first { it["skuId"] == sku["id"] }["onHand"].asInt()

        // Send stock: two cartons of one batch to Ramesh; the portal prints one QR label per carton.
        val expiry = goodExpiry(5)
        val note =
            postJson(
                "/api/v1/inbound-notes",
                """{"brandId":"$brandId","stockistId":"$ramesh","lines":[{"skuId":"${sku["id"].asString()}","units":36,"unitsPerCarton":24,
                    "batchNumber":"KC-MILESTONE","expiryDate":"$expiry"}]}""",
                brand,
            )
        assertThat(note["cartons"]).hasSize(2)

        // Ramesh opens the delivery in the stockist app, scans both cartons and photographs the shelf.
        val stockist = stockistBearer(ramesh)
        val waiting = getJson("/api/v1/stockists/$ramesh/inbound-notes", stockist).first { it["id"] == note["id"] }
        assertThat(waiting["brandName"].asString()).isEqualTo("Saffron Hearth")
        val received = receiveAll(waiting, stockist, key = "milestone-${note["id"].asString()}")
        assertThat(received["status"].asString()).isEqualTo("RECEIVED")

        // The brand's stock page shows the new batch at Ramesh in Baner, straight from the ledger.
        val stock = getJson("/api/v1/brands/$brandId/stock", brand)["skus"].first { it["skuId"] == sku["id"] }
        assertThat(stock["onHand"].asInt()).isEqualTo(before + 36)
        val batch = stock["batches"].first { it["batchNumber"].asString() == "KC-MILESTONE" }
        assertThat(batch["stockistName"].asString()).isEqualTo("Ramesh Joshi")
        assertThat(batch["areaName"].asString()).isEqualTo("Baner")
        assertThat(batch["expiryDate"].asString()).isEqualTo(expiry.toString())
        assertThat(batch["onHand"].asInt()).isEqualTo(36)
    }
}
