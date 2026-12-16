// Build step 2 milestone: "a brand and a stockist can be approved", end to end on seed data,
// exactly as an ops user does it from the approvals screen (O4). Rules: IDN-02, CAT-02, OPS-01.

package com.microstock.app

import com.microstock.catalogue.api.BrandCheck
import com.microstock.identity.api.StockistCheck
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class MilestoneStep2IT : AppIntegrationTest() {
    @Test
    fun `ops approve the seeded stockist application and the seeded brand sign-up`() {
        val ops = staffBearer()

        // Stockist: Kavita Deshmukh applied with all five documents.
        val stockistId = PunePilotSeed.STOCKIST_APPLICANT.toString()
        val queued = getJson("/api/v1/stockists/applications", ops).first { it["id"].asString() == stockistId }
        assertThat(queued["displayName"].asString()).isEqualTo("Kavita Deshmukh")
        StockistCheck.entries.forEach {
            mockMvc.get("/api/v1/stockists/$stockistId/documents/$it") { header("Authorization", ops) }.andExpect { status { isOk() } }
            patchJson(
                "/api/v1/stockists/$stockistId/verification",
                """{"check":"$it","decision":"APPROVE","reason":"Document checked"}""",
                ops,
            )
        }
        val stockist =
            patchJson("/api/v1/stockists/$stockistId/verification", """{"decision":"APPROVE","reason":"All five checks passed"}""", ops)
        assertThat(stockist["status"].asString()).isEqualTo("APPROVED")

        // Brand: Millet Mornings signed up with its three documents; its store page doesn't exist yet.
        val brandId = PunePilotSeed.BRAND_APPLICANT.toString()
        mockMvc.get("/api/v1/storefront/millet-mornings").andExpect { status { isNotFound() } }
        assertThat(texts(getJson("/api/v1/brands", ops), "id")).contains(brandId)
        BrandCheck.entries.forEach {
            patchJson("/api/v1/brands/$brandId/verification", """{"check":"$it","decision":"APPROVE","reason":"Document checked"}""", ops)
        }
        val brand = patchJson("/api/v1/brands/$brandId/verification", """{"decision":"APPROVE","reason":"All three checks passed"}""", ops)
        assertThat(brand["status"].asString()).isEqualTo("VERIFIED")
        assertThat(getJson("/api/v1/storefront/millet-mornings", null)["displayName"].asString()).isEqualTo("Millet Mornings")
    }
}
