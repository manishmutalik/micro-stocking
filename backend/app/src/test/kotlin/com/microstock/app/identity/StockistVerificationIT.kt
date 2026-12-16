// A stockist application from apply to approval, through HTTP. Module: identity (module 1).
// Rules: IDN-02 (five checks), IDN-03 (own profile only), IDN-04 (encrypted, views audited), OPS-01.

package com.microstock.app.identity

import com.microstock.app.AppIntegrationTest
import com.microstock.identity.api.IdentityApi
import com.microstock.identity.api.StockistCheck
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post

class StockistVerificationIT : AppIntegrationTest() {
    @Autowired lateinit var jdbc: JdbcClient

    @Autowired lateinit var identity: IdentityApi

    private val baner = """"cityId":"${PunePilotSeed.CITY_PUNE}","latitude":18.561,"longitude":73.781"""

    /** Applies as a new stockist and returns (bearer scoped to the profile, stockist ID). */
    private fun apply(): Pair<String, String> {
        val applicant = signInWithOtp(randomPhone(), "STOCKIST")
        val body = """{"displayName":"Test Applicant","address":"Flat 1, Baner",$baner,"preferredLanguage":"mr"}"""
        val created = postJson("/api/v1/stockists/applications", body, applicant)
        assertThat(created["status"].asString()).isEqualTo("APPLIED")
        assertThat(created["areaName"].asString()).isEqualTo("Baner")
        return refreshed(applicant) to created["id"].asString()
    }

    private fun uploadAll(
        bearer: String,
        id: String,
    ) = StockistCheck.entries.forEach { uploadPut("/api/v1/stockists/$id/documents/$it", PNG, "image/png", bearer) }

    private fun decide(
        id: String,
        body: String,
        ops: String,
    ) = mockMvc.patch("/api/v1/stockists/$id/verification") {
        contentType = MediaType.APPLICATION_JSON
        content = body
        header("Authorization", ops)
    }

    @Test
    fun `a stockist is approved only when all five checks pass, then becomes assignable (IDN-02)`() {
        val (applicant, id) = apply()
        uploadAll(applicant, id)
        val ops = staffBearer()
        val checks = StockistCheck.entries
        checks.dropLast(1).forEach { check ->
            patchJson("/api/v1/stockists/$id/verification", """{"check":"$check","decision":"APPROVE","reason":"Looks right"}""", ops)
        }
        // 4 of 5: approval is refused and the stockist can't be assigned anything.
        decide(id, """{"decision":"APPROVE","reason":"Ready"}""", ops).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("CHECKS_INCOMPLETE") }
            jsonPath("$.details.outstanding[0]") { value("FSSAI_REGISTRATION") }
        }
        assertThat(identity.isStockistAssignable(StockistId.parse(id))).isFalse()

        patchJson("/api/v1/stockists/$id/verification", """{"check":"${checks.last()}","decision":"APPROVE","reason":"OK"}""", ops)
        val approved = patchJson("/api/v1/stockists/$id/verification", """{"decision":"APPROVE","reason":"All checks passed"}""", ops)
        assertThat(approved["status"].asString()).isEqualTo("APPROVED")
        assertThat(identity.isStockistAssignable(StockistId.parse(id))).isTrue()
        assertThat(outboxCount("StockistApproved", id)).isEqualTo(1)
    }

    @Test
    fun `a check without an uploaded document can't be approved (IDN-02)`() {
        val (_, id) = apply()
        decide(id, """{"check":"SOCIETY_NOC","decision":"APPROVE","reason":"x"}""", staffBearer()).andExpect { status { isConflict() } }
    }

    @Test
    fun `a rejected check carries the reason back to the stockist, and a new upload goes back to review (IDN-02)`() {
        val (applicant, id) = apply()
        uploadAll(applicant, id)
        patchJson(
            "/api/v1/stockists/$id/verification",
            """{"check":"ID_PROOF","decision":"REJECT","reason":"Photo is blurred"}""",
            staffBearer(),
        )
        val mine = getJson("/api/v1/stockists/$id", applicant)
        assertThat(mine["checks"][0]["status"].asString()).isEqualTo("REJECTED")
        assertThat(mine["checks"][0]["reviewNote"].asString()).isEqualTo("Photo is blurred")
        val reuploaded = uploadPut("/api/v1/stockists/$id/documents/ID_PROOF", PNG, "image/png", applicant)
        assertThat(reuploaded["checks"][0]["status"].asString()).isEqualTo("PENDING")
    }

    @Test
    fun `suspending stops a stockist being assignable and publishes StockistSuspended, and reactivating restores it`() {
        val id = PunePilotSeed.STOCKIST_3.toString()
        val ops = staffBearer()
        patchJson("/api/v1/stockists/$id/verification", """{"decision":"SUSPEND","reason":"Missed counts"}""", ops)
        assertThat(identity.isStockistAssignable(PunePilotSeed.STOCKIST_3)).isFalse()
        assertThat(outboxCount("StockistSuspended", id)).isEqualTo(1)
        patchJson("/api/v1/stockists/$id/verification", """{"decision":"REACTIVATE","reason":"Counts done"}""", ops)
        assertThat(identity.isStockistAssignable(PunePilotSeed.STOCKIST_3)).isTrue()
        assertThat(outboxCount("StockistReactivated", id)).isEqualTo(1)
    }

    @Test
    fun `every decision needs a reason and is written to the audit log (OPS-01)`() {
        val (applicant, id) = apply()
        uploadAll(applicant, id)
        decide(id, """{"check":"ID_PROOF","decision":"APPROVE","reason":" "}""", staffBearer()).andExpect { status { isBadRequest() } }
        patchJson(
            "/api/v1/stockists/$id/verification",
            """{"check":"ID_PROOF","decision":"APPROVE","reason":"Matches name"}""",
            staffBearer(),
        )
        val reason =
            jdbc
                .sql("SELECT reason FROM audit_log WHERE entity_type = 'Stockist' AND entity_id = :id AND category = 'APPROVALS'")
                .param("id", id)
                .query(String::class.java)
                .single()
        assertThat(reason).isEqualTo("Matches name")
    }

    @Test
    fun `documents are stored encrypted and every view is audited (IDN-04)`() {
        val (applicant, id) = apply()
        uploadPut("/api/v1/stockists/$id/documents/POLICE_VERIFICATION", PNG, "image/png", applicant)
        val stored =
            jdbc
                .sql("SELECT ciphertext FROM stockist_documents WHERE stockist_id = CAST(:id AS uuid)")
                .param("id", id)
                .query(ByteArray::class.java)
                .single()
        assertThat(stored).isNotEqualTo(PNG)
        assertThat(String(stored, Charsets.ISO_8859_1)).doesNotContain("PNG")

        val viewed =
            mockMvc
                .get("/api/v1/stockists/$id/documents/POLICE_VERIFICATION") { header("Authorization", staffBearer()) }
                .andExpect { status { isOk() } }
                .andReturn()
        assertThat(viewed.response.contentAsByteArray).isEqualTo(PNG)
        val views =
            jdbc
                .sql("SELECT count(*) FROM audit_log WHERE action = 'stockist.document.viewed' AND entity_id = :e")
                .param("e", "$id/POLICE_VERIFICATION")
                .query(Long::class.java)
                .single()
        assertThat(views).isEqualTo(1)
    }

    @Test
    fun `a stockist can't see another stockist's application or documents (IDN-03)`() {
        val (_, id) = apply()
        val (other, _) = apply()
        mockMvc.get("/api/v1/stockists/$id") { header("Authorization", other) }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/v1/stockists/$id/documents/ID_PROOF") { header("Authorization", other) }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/v1/stockists/applications") { header("Authorization", other) }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `stockists can't approve themselves (OPS only)`() {
        val (applicant, id) = apply()
        decide(id, """{"decision":"APPROVE","reason":"me"}""", applicant).andExpect { status { isForbidden() } }
    }

    @Test
    fun `an address outside every delivery area is refused`() {
        val applicant = signInWithOtp(randomPhone(), "STOCKIST")
        mockMvc
            .post("/api/v1/stockists/applications") {
                contentType = MediaType.APPLICATION_JSON
                content =
                    """{"displayName":"Far","address":"Mumbai","cityId":"${PunePilotSeed.CITY_PUNE}","latitude":19.07,"longitude":72.87}"""
                header("Authorization", applicant)
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value("We don't serve this address yet. We'll be in touch when we open in your area.") }
            }
    }

    @Test
    fun `the approvals queue lists applications with their check counts`() {
        val (applicant, id) = apply()
        uploadAll(applicant, id)
        val queue = getJson("/api/v1/stockists/applications", staffBearer())
        val mine = queue.first { it["id"].asString() == id }
        assertThat(mine["approvedChecks"].asInt()).isZero()
        assertThat(mine["totalChecks"].asInt()).isEqualTo(5)
        assertThat(texts(mine["checks"], "status")).containsOnly("PENDING")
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
