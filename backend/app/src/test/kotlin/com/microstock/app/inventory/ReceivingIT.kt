// Planning and receiving stock end to end. Rules: INV-01, INV-02, IDN-02, IDN-03, STK-01, BRP-03.

package com.microstock.app.inventory

import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

class ReceivingIT : InventoryTestSupport() {
    @Autowired lateinit var jdbc: JdbcClient

    @Autowired lateinit var ledger: JdbcLedger

    private val asha = PunePilotSeed.STOCKIST_1

    @Test
    fun `a planned delivery is scanned in and shows by batch from the ledger (INV-01, BRP-03)`() {
        val brand = newBrandWithSku()
        val note = plan(brand, asha, units = 50, perCarton = 24, batch = "TB-01")
        assertThat(note["cartons"].toList().map { it["expectedUnits"].asInt() }).containsExactly(24, 24, 2)
        assertThat(note["cartons"].toList().map { it["labelCode"].asString() }).allMatch { it.startsWith("MS-") }

        val received = receiveAll(note, stockistBearer(asha))
        assertThat(received["status"].asString()).isEqualTo("RECEIVED")

        val stock = skuStock(brand)
        assertThat(stock["onHand"].asInt()).isEqualTo(50)
        assertThat(stock["sellable"].asInt()).isEqualTo(50)
        val batch = stock["batches"].single()
        assertThat(batch["batchNumber"].asString()).isEqualTo("TB-01")
        assertThat(batch["stockistName"].asString()).isEqualTo("Asha Deshpande")
        assertThat(batch["areaName"].asString()).isEqualTo("Baner")
        assertThat(ledger.batchesOutOfStepWithLedger()).isEmpty()
    }

    @Test
    fun `refuses inbound stock with under the minimum shelf life at receiving (INV-02)`() {
        val brand = newBrandWithSku()
        val note = plan(brand, asha, units = 10, perCarton = 10, batch = "TB-02")
        val label = note["cartons"][0]["labelCode"].asString()
        val shortExpiry = today.plusMonths(2)
        val received =
            receive(
                note["id"].asString(),
                """{"cartons":[{"labelCode":"$label","receivedUnits":10,"expiryDate":"$shortExpiry"}],"photoKey":"${photo(
                    stockistBearer(asha),
                )}"}""",
                stockistBearer(asha),
            )
        assertThat(received["status"].asString()).isEqualTo("RECEIVED_WITH_ISSUES")
        assertThat(received["cartons"][0]["status"].asString()).isEqualTo("REFUSED")
        assertThat(received["cartons"][0]["issue"].asString()).contains("3 months")
        assertThat(skuStock(brand)["onHand"].asInt()).isZero()
    }

    @Test
    fun `accepts stock with more than the receiving minimum even when under the 12-month product rule (INV-02)`() {
        val brand = newBrandWithSku()
        // Receiving uses shelfLife.minMonthsAtReceiving (3), not CAT-01's 12 months.
        val received =
            receiveAll(plan(brand, asha, units = 6, perCarton = 6, batch = "TB-4M", expiry = today.plusMonths(4)), stockistBearer(asha))
        assertThat(received["status"].asString()).isEqualTo("RECEIVED")
        assertThat(skuStock(brand)["onHand"].asInt()).isEqualTo(6)
    }

    @Test
    fun `refuses to plan stock that would be refused at receiving, in plain words (INV-02, BRP-04)`() {
        val brand = newBrandWithSku()
        mockMvc
            .post("/api/v1/inbound-notes") {
                contentType = MediaType.APPLICATION_JSON
                content =
                    """{"brandId":"${brand.brandId}","stockistId":"$asha","lines":[{"skuId":"${brand.skuId}","units":5,"unitsPerCarton":5,
                       "batchNumber":"X","expiryDate":"${today.plusMonths(2)}"}]}"""
                header("Authorization", brand.bearer)
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value(org.hamcrest.Matchers.containsString("the stockist will refuse it")) }
            }
    }

    @Test
    fun `missing cartons, short and damaged units are flagged and only good units enter the ledger`() {
        val brand = newBrandWithSku()
        val note = plan(brand, asha, units = 30, perCarton = 10, batch = "TB-03")
        val labels = note["cartons"].toList().map { it["labelCode"].asString() }
        val body =
            """{"cartons":[{"labelCode":"${labels[0]}","receivedUnits":10,"damagedUnits":2},{"labelCode":"${labels[1]}","receivedUnits":9}],
                "photoKey":"${photo(stockistBearer(asha))}"}"""
        val received = receive(note["id"].asString(), body, stockistBearer(asha))
        assertThat(received["status"].asString()).isEqualTo("RECEIVED_WITH_ISSUES")
        assertThat(received["cartons"].toList().map { it["status"].asString() }).containsExactly("RECEIVED", "RECEIVED", "MISSING")
        assertThat(skuStock(brand)["onHand"].asInt()).isEqualTo(17)
    }

    @Test
    fun `a retried receive with the same idempotency key is recorded once (STK-01)`() {
        val brand = newBrandWithSku()
        val note = plan(brand, asha, units = 12, perCarton = 12, batch = "TB-04")
        val label = note["cartons"][0]["labelCode"].asString()
        val body = """{"cartons":[{"labelCode":"$label","receivedUnits":12}],"photoKey":"${photo(stockistBearer(asha))}"}"""
        receive(note["id"].asString(), body, stockistBearer(asha), key = "receive-${note["id"].asString()}")
        val replay = receive(note["id"].asString(), body, stockistBearer(asha), key = "receive-${note["id"].asString()}")
        assertThat(replay["status"].asString()).isEqualTo("RECEIVED")
        assertThat(skuStock(brand)["onHand"].asInt()).isEqualTo(12)
    }

    @Test
    fun `a receive needs a shelf photo (INV-01)`() {
        val brand = newBrandWithSku()
        val note = plan(brand, asha, units = 5, perCarton = 5, batch = "TB-05")
        mockMvc
            .post("/api/v1/inbound-notes/${note["id"].asString()}/receive") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"cartons":[],"photoKey":null}"""
                header("Authorization", stockistBearer(asha))
            }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `stock can't be planned for a stockist who isn't approved (IDN-02)`() {
        val brand = newBrandWithSku()
        val applicant = signInWithOtp(randomPhone(), "STOCKIST")
        val applied =
            postJson(
                "/api/v1/stockists/applications",
                """{"displayName":"New Applicant","address":"Flat 2, Baner","cityId":"${PunePilotSeed.CITY_PUNE}",
                    "latitude":18.561,"longitude":73.781,"preferredLanguage":"en"}""",
                applicant,
            )
        mockMvc
            .post("/api/v1/inbound-notes") {
                contentType = MediaType.APPLICATION_JSON
                content =
                    """{"brandId":"${brand.brandId}","stockistId":"${applied["id"].asString()}","lines":[{"skuId":"${brand.skuId}",
                       "units":5,"unitsPerCarton":5,"batchNumber":"X","expiryDate":"${goodExpiry()}"}]}"""
                header("Authorization", brand.bearer)
            }.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("STOCKIST_NOT_ASSIGNABLE") }
            }
    }

    @Test
    fun `brands see only their own stock and stockists only their own deliveries (IDN-03)`() {
        val mine = newBrandWithSku()
        val other = newBrandWithSku()
        val note = plan(mine, asha, units = 5, perCarton = 5, batch = "TB-06")
        mockMvc.get("/api/v1/brands/${mine.brandId}/stock") { header("Authorization", other.bearer) }.andExpect { status { isNotFound() } }
        mockMvc
            .get("/api/v1/inbound-notes/${note["id"].asString()}") {
                header("Authorization", other.bearer)
            }.andExpect { status { isNotFound() } }
        val ramesh = stockistBearer(PunePilotSeed.STOCKIST_2)
        mockMvc
            .get(
                "/api/v1/inbound-notes/${note["id"].asString()}",
            ) { header("Authorization", ramesh) }
            .andExpect { status { isNotFound() } }
        mockMvc.get("/api/v1/stockists/$asha/inbound-notes") { header("Authorization", ramesh) }.andExpect { status { isNotFound() } }
        assertThat(texts(getJson("/api/v1/stockists/$asha/inbound-notes", stockistBearer(asha)), "id")).contains(note["id"].asString())
    }

    @Test
    fun `the movement ledger can't be edited or deleted (INV-01)`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 4, "TB-07")
        assertThatThrownBy { jdbc.sql("UPDATE stock_movements SET on_hand_delta = 100").update() }.hasMessageContaining("append-only")
        assertThatThrownBy { jdbc.sql("DELETE FROM stock_movements").update() }.hasMessageContaining("append-only")
    }

    @Test
    fun `suggests a split of whole cartons across the verified stockists`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 24, "TB-08")
        val split = getJson("/api/v1/brands/${brand.brandId}/inbound-split?skuId=${brand.skuId}&units=48&unitsPerCarton=24", brand.bearer)
        // Other tests approve more stockists in this shared database, so check the three seeded ones are offered.
        assertThat(split.toList().map { it["stockistName"].asString() }).contains("Asha Deshpande", "Ramesh Joshi", "Meera Patil")
        assertThat(split.toList().sumOf { it["suggestedUnits"].asInt() }).isEqualTo(48)
        assertThat(split.toList().map { it["suggestedUnits"].asInt() }).allMatch { it % 24 == 0 }
        // Asha already holds some, so the cartons go to stockists who hold none first.
        assertThat(split.first { it["stockistId"].asString() == asha.toString() }["suggestedUnits"].asInt()).isZero()
    }
}
