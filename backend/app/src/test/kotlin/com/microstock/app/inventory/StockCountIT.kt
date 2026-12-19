// The guided stock count end to end. Rules: INV-08, IDN-03, STK-01.

package com.microstock.app.inventory

import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.post

class StockCountIT : InventoryTestSupport() {
    @Autowired lateinit var ledger: JdbcLedger

    @Test
    fun `a count difference creates an adjustment movement and lowers the accuracy score (INV-08)`() {
        val meera = PunePilotSeed.STOCKIST_3
        val bearer = stockistBearer(meera)
        val brand = newBrandWithSku()
        stockUp(brand, meera, 20, "C-1")

        val count = postJson("/api/v1/stock-counts", """{"stockistId":"$meera"}""", bearer)
        assertThat(count["status"].asString()).isEqualTo("OPEN")
        // Blind count: the stockist doesn't see what the ledger expects.
        assertThat(count["lines"].toList()).allMatch { it["expectedUnits"].isNull }
        // Ops see what the ledger expects; count every batch exactly except our SKU, where 2 are missing.
        val expected = getJson("/api/v1/stock-counts/${count["id"].asString()}", staffBearer())["lines"]
        val body =
            expected.joinToString(",") {
                val counted = if (it["skuId"].asString() == brand.skuId) 18 else it["expectedUnits"].asInt()
                """{"batchId":"${it["batchId"].asString()}","countedUnits":$counted}"""
            }
        val key = "count-${count["id"].asString()}"
        val submitted = submit(count["id"].asString(), """{"lines":[$body]}""", bearer, key)
        submit(count["id"].asString(), """{"lines":[$body]}""", bearer, key) // retried upload (STK-01)

        assertThat(submitted["status"].asString()).isEqualTo("SUBMITTED")
        assertThat(submitted["unitsOff"].asInt()).isEqualTo(2)
        assertThat(submitted["accuracyBps"].asInt()).isLessThan(10_000)
        assertThat(skuStock(brand)["onHand"].asInt()).isEqualTo(18)
        assertThat(ledger.batchesOutOfStepWithLedger()).isEmpty()
        val batch =
            ledger
                .forSku(
                    com.microstock.shared.api.ids.SkuId
                        .parse(brand.skuId),
                    meera,
                ).single()
        assertThat(ledger.movements(batch.id).first().reason).isEqualTo("Stock count: counted 18, ledger said 20")
    }

    @Test
    fun `a stockist can't start or read another stockist's count (IDN-03)`() {
        mockMvc
            .post("/api/v1/stock-counts") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"stockistId":"${PunePilotSeed.STOCKIST_1}"}"""
                header("Authorization", stockistBearer(PunePilotSeed.STOCKIST_2))
            }.andExpect { status { isNotFound() } }
    }

    private fun submit(
        id: String,
        body: String,
        bearer: String,
        key: String,
    ) = objectMapper.readTree(
        mockMvc
            .post("/api/v1/stock-counts/$id/submit") {
                contentType = MediaType.APPLICATION_JSON
                content = body
                header("Authorization", bearer)
                header("Idempotency-Key", key)
            }.andExpect { status { isOk() } }
            .andReturn()
            .response.contentAsString,
    )
}
