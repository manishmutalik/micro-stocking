// Helpers for inventory integration tests: a fresh verified brand with its own SKU (so tests never
// share stock), stockist tokens for the seeded Baner stockists, and stocking up through the real
// plan → photo → receive endpoints.

package com.microstock.app.inventory

import com.microstock.app.AppIntegrationTest
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

abstract class InventoryTestSupport : AppIntegrationTest() {
    /** Today in Pune, the date expiry rules use. */
    val today: LocalDate get() = LocalDate.now(ZoneId.of("Asia/Kolkata"))

    /** A receivable expiry: the 12-month inbound minimum (seeded) plus [extraMonths]. */
    fun goodExpiry(extraMonths: Long = 1): LocalDate = today.plusMonths(12 + extraMonths)

    /** A bearer for a seeded stockist. */
    fun stockistBearer(stockist: StockistId): String =
        "Bearer " + tokens.issue(AuthenticatedUser(UserId.new(), setOf(Role.STOCKIST), stockistId = stockist)).token

    /** A brand with one active 24-month SKU: (brand bearer, brand ID, SKU ID). */
    data class TestBrand(
        val bearer: String,
        val brandId: String,
        val skuId: String,
    )

    /** Signs up and verifies a new brand with one SKU. */
    fun newBrandWithSku(): TestBrand {
        val (bearer, brandId, _) = signUpBrand()
        uploadAndApproveBrand(bearer, brandId)
        val barcode = "89" + (1..11).joinToString("") { Random.nextInt(10).toString() }
        val sku =
            postJson(
                "/api/v1/brands/$brandId/skus",
                """{"name":"Test Millet Bar","packSize":"40 g","mrpPaise":5000,"sellingPricePaise":4500,"weightGrams":40,
                    "shelfLifeMonths":24,"barcode":"$barcode"}""",
                bearer,
            )
        return TestBrand(bearer, brandId, sku["id"].asString())
    }

    /** Plans one note for [stockist] with one line; returns the note. */
    fun plan(
        brand: TestBrand,
        stockist: StockistId,
        units: Int,
        perCarton: Int,
        batch: String,
        expiry: LocalDate = goodExpiry(),
    ): JsonNode =
        postJson(
            "/api/v1/inbound-notes",
            """{"brandId":"${brand.brandId}","stockistId":"$stockist","lines":[{"skuId":"${brand.skuId}","units":$units,
                "unitsPerCarton":$perCarton,"batchNumber":"$batch","expiryDate":"$expiry"}]}""",
            brand.bearer,
        )

    /** Uploads a shelf photo as [bearer] and returns its key. */
    fun photo(bearer: String): String {
        val result =
            mockMvc
                .multipart("/api/v1/stock-photos") {
                    file(MockMultipartFile("file", "shelf.png", "image/png", PNG))
                    header("Authorization", bearer)
                }.andExpect { status { isCreated() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)["key"].asString()
    }

    /** Receives every carton of [note] in full as [bearer]; returns the received note. */
    fun receiveAll(
        note: JsonNode,
        bearer: String,
        key: String? = null,
    ): JsonNode {
        val cartons =
            note["cartons"].toList().joinToString(",") {
                """{"labelCode":"${it["labelCode"].asString()}","receivedUnits":${it["expectedUnits"].asInt()}}"""
            }
        return receive(note["id"].asString(), """{"cartons":[$cartons],"photoKey":"${photo(bearer)}"}""", bearer, key)
    }

    /** POSTs a receive body, expects 200. */
    fun receive(
        noteId: String,
        body: String,
        bearer: String,
        key: String? = null,
    ): JsonNode {
        val result =
            mockMvc
                .post("/api/v1/inbound-notes/$noteId/receive") {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    header("Authorization", bearer)
                    key?.let { header("Idempotency-Key", it) }
                }.andReturn()
        check(result.response.status == 200) { "Receive failed: ${result.response.contentAsString}" }
        return objectMapper.readTree(result.response.contentAsString)
    }

    /** Plans and receives [units] for [stockist] in one go. */
    fun stockUp(
        brand: TestBrand,
        stockist: StockistId,
        units: Int,
        batch: String,
        expiry: LocalDate = goodExpiry(),
    ): JsonNode = receiveAll(plan(brand, stockist, units, units, batch, expiry), stockistBearer(stockist))

    /** The brand's stock line for its test SKU. */
    fun skuStock(brand: TestBrand): JsonNode =
        getJson("/api/v1/brands/${brand.brandId}/stock", brand.bearer)["skus"].first { it["skuId"].asString() == brand.skuId }
}
