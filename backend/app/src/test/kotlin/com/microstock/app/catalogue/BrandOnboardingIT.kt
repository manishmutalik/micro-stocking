// A brand from sign-up to a live Storefront page, through HTTP. Module: catalogue (module 2).
// Rules: CAT-01, CAT-02, CAT-03, CAT-05, OPS-01.

package com.microstock.app.catalogue

import com.microstock.app.AppIntegrationTest
import com.microstock.catalogue.api.BrandCheck
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import kotlin.random.Random

class BrandOnboardingIT : AppIntegrationTest() {
    @Autowired lateinit var jdbc: JdbcClient

    private fun signUp(plan: String = "STOREFRONT"): Triple<String, String, String> {
        val result = signUpBrand(plan)
        val brand = getJson("/api/v1/brands/${result.second}", result.first)
        assertThat(brand["status"].asString()).isEqualTo("PENDING")
        assertThat(brand["bankAccountLast4"].asString()).isEqualTo("7890")
        assertThat(brand.has("bankAccountNumber")).isFalse()
        return result
    }

    private fun addSku(
        bearer: String,
        brandId: String,
        shelfLifeMonths: Int = 12,
        coldChain: Boolean = false,
    ) = mockMvc.post("/api/v1/brands/$brandId/skus") {
        contentType = MediaType.APPLICATION_JSON
        header("Authorization", bearer)
        content =
            """{"name":"Ragi Cookies","packSize":"200 g","mrpPaise":19900,"sellingPricePaise":17900,"weightGrams":200,
               "shelfLifeMonths":$shelfLifeMonths,"barcode":"89${Random.nextLong(
                10_000_000_000L,
                99_999_999_999L,
            )}","coldChain":$coldChain}"""
    }

    @Test
    fun `an unverified brand's page returns not found, and after approval it shows only its own products (CAT-02, CAT-03)`() {
        val (bearer, brandId, slug) = signUp()
        addSku(bearer, brandId).andExpect { status { isCreated() } }
        mockMvc.get("/api/v1/storefront/$slug").andExpect { status { isNotFound() } }

        uploadAndApproveBrand(bearer, brandId)

        val page = getJson("/api/v1/storefront/$slug", null)
        assertThat(page["displayName"].asString()).isEqualTo("Test Foods")
        assertThat(texts(page["products"], "name")).containsExactly("Ragi Cookies")
        val seedSaffron = getJson("/api/v1/storefront/saffron-hearth", null)
        assertThat(seedSaffron["products"]).hasSize(7)
        assertThat(texts(seedSaffron["products"], "name")).doesNotContain("Ragi Cookies")
        assertThat(outboxCount("BrandApproved", brandId)).isEqualTo(1)
    }

    @Test
    fun `a brand can't be approved until GST, FSSAI and bank account are all approved (CAT-02)`() {
        val (bearer, brandId, _) = signUp()
        BrandCheck.entries.forEach { uploadPut("/api/v1/brands/$brandId/documents/$it", PNG, "application/pdf", bearer) }
        val ops = staffBearer()
        patchJson("/api/v1/brands/$brandId/verification", """{"check":"GST_REGISTRATION","decision":"APPROVE","reason":"ok"}""", ops)
        mockMvc
            .patch("/api/v1/brands/$brandId/verification") {
                contentType = MediaType.APPLICATION_JSON
                header("Authorization", ops)
                content = """{"decision":"APPROVE","reason":"go"}"""
            }.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("CHECKS_INCOMPLETE") }
            }
    }

    @Test
    fun `a 10-month shelf-life SKU is rejected with a clear message (CAT-01)`() {
        val (bearer, brandId, _) = signUp()
        addSku(bearer, brandId, shelfLifeMonths = 10).andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.code") { value("SKU_REJECTED") }
            jsonPath("$.message") { value("Shelf life must be at least 12 months.") }
            jsonPath("$.details.rejections[0].field") { value("shelfLifeMonths") }
        }
    }

    @Test
    fun `a SKU that needs a cold chain is rejected (CAT-01)`() {
        val (bearer, brandId, _) = signUp()
        addSku(bearer, brandId, coldChain = true).andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.details.rejections[0].field") { value("coldChain") }
        }
    }

    @Test
    fun `deactivating a SKU hides it from the Storefront and publishes SkuDeactivated`() {
        val (bearer, brandId, slug) = signUp()
        val sku = objectMapper.readTree(addSku(bearer, brandId).andReturn().response.contentAsString)
        uploadAndApproveBrand(bearer, brandId)
        patchJson("/api/v1/skus/${sku["id"].asString()}", """{"status":"INACTIVE"}""", bearer)
        assertThat(getJson("/api/v1/storefront/$slug", null)["products"]).isEmpty()
        assertThat(outboxCount("SkuDeactivated", sku["id"].asString())).isEqualTo(1)
        assertThat(outboxCount("SkuCreated", sku["id"].asString())).isEqualTo(1)
    }

    @Test
    fun `moving from Storefront to Fulfil starts next billing month and keeps the SKUs (CAT-05)`() {
        val (bearer, brandId, _) = signUp()
        addSku(bearer, brandId).andExpect { status { isCreated() } }
        uploadAndApproveBrand(bearer, brandId)
        val changed = postJson("/api/v1/brands/$brandId/plan-change", """{"plan":"FULFIL"}""", bearer)
        assertThat(changed["plan"].asString()).isEqualTo("STOREFRONT")
        assertThat(changed["pendingPlan"].asString()).isEqualTo("FULFIL")
        assertThat(changed["pendingPlanFrom"].asString()).endsWith("-01")
        assertThat(getJson("/api/v1/brands/$brandId/skus", bearer)).hasSize(1)
        assertThat(outboxCount("BrandPlanChanged", brandId)).isEqualTo(1)
    }

    @Test
    fun `a Fulfil brand can't move back to Storefront until that is decided (CAT-05)`() {
        val (bearer, brandId, _) = signUp(plan = "FULFIL")
        mockMvc
            .post("/api/v1/brands/$brandId/plan-change") {
                contentType = MediaType.APPLICATION_JSON
                header("Authorization", bearer)
                content = """{"plan":"STOREFRONT"}"""
            }.andExpect { status { isConflict() } }
    }

    @Test
    fun `a malformed GSTIN is refused in plain language`() {
        val user = signInWithOtp(randomPhone(), "BRAND")
        mockMvc
            .post("/api/v1/brands") {
                contentType = MediaType.APPLICATION_JSON
                header("Authorization", user)
                content =
                    """{"legalName":"X","displayName":"X Foods","cityId":"${PunePilotSeed.CITY_PUNE}","gstin":"123","fssaiLicence":"11500000000099",
                        "contactName":"X","bankAccountName":"X","bankIfsc":"HDFC0001234","bankAccountNumber":"001234567890","plan":"STOREFRONT"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value("GSTIN should be 15 characters, like 27ABCDE1234F1Z5.") }
            }
    }

    @Test
    fun `plan prices come from Business settings`() {
        val plans = getJson("/api/v1/plans", null)
        val storefront = plans.first { it["plan"].asString() == "STOREFRONT" }
        assertThat(storefront["monthlyFeePaise"].asLong()).isEqualTo(79_900)
        assertThat(storefront["firstMonthFree"].asBoolean()).isTrue()
        assertThat(plans.first { it["plan"].asString() == "FULFIL" }["monthlyFeePaise"].asLong()).isEqualTo(750_000)
    }

    private fun outboxCount(
        type: String,
        aggregateId: String,
    ): Long =
        jdbc
            .sql("SELECT count(*) FROM outbox_events WHERE event_type = :t AND aggregate_id = :a")
            .param("t", type)
            .param("a", aggregateId)
            .query(Long::class.java)
            .single()
}
