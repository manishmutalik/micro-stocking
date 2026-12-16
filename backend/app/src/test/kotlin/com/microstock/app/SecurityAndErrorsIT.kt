// Auth, roles and the shared error format, tested through HTTP. Module: app (module 0).
// Rules: OPS-01, OPS-02, IDN-03.

package com.microstock.app

import com.microstock.shared.api.auth.Role
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put

class SecurityAndErrorsIT : AppIntegrationTest() {
    @Test
    fun `a request without a token gets 401 in the shared error format with a request ID`() {
        mockMvc
            .get("/api/v1/settings") { header("X-Request-Id", "test-req-1") }
            .andExpect {
                status { isUnauthorized() }
                header { string("X-Request-Id", "test-req-1") }
                jsonPath("$.code") { value("UNAUTHENTICATED") }
                jsonPath("$.message") { isNotEmpty() }
                jsonPath("$.requestId") { value("test-req-1") }
                jsonPath("$.details") { isMap() }
            }
    }

    @Test
    fun `a forged token is refused`() {
        val forged = bearer(Role.ADMIN).dropLast(4) + "AAAA"
        mockMvc.get("/api/v1/settings") { header("Authorization", forged) }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `brand users, stockists and customers cannot read Business settings (IDN-03)`() {
        listOf(Role.BRAND_USER, Role.STOCKIST, Role.CUSTOMER).forEach { role ->
            mockMvc
                .get("/api/v1/settings") { header("Authorization", bearer(role)) }
                .andExpect {
                    status { isForbidden() }
                    jsonPath("$.code") { value("FORBIDDEN") }
                }
        }
    }

    @Test
    fun `ops can list settings but cannot change them (OPS-02)`() {
        mockMvc
            .get("/api/v1/settings") { header("Authorization", bearer(Role.OPS)) }
            .andExpect {
                status { isOk() }
                jsonPath("$[?(@.key == 'fees.deliveryPerOrder')].value") { value("5900") }
                jsonPath("$[?(@.key == 'support.autoReshipLimit')].openDecision") { isNotEmpty() }
            }
        mockMvc
            .put("/api/v1/settings/delivery.expressFee") {
                header("Authorization", bearer(Role.OPS))
                contentType = MediaType.APPLICATION_JSON
                content = """{"value":"8900","reason":"test"}"""
            }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `an admin changes a setting with a reason (OPS-01, OPS-02)`() {
        mockMvc
            .put("/api/v1/settings/stockist.accuracyBonusPerOrder") {
                header("Authorization", bearer(Role.ADMIN))
                contentType = MediaType.APPLICATION_JSON
                content = """{"value":"600","reason":"Bonus trial","cityId":"00000000-0000-7000-8000-000000000001"}"""
            }.andExpect {
                status { isOk() }
                jsonPath("$.value") { value("600") }
                jsonPath("$.cityId") { value("00000000-0000-7000-8000-000000000001") }
            }
    }

    @Test
    fun `a settings change without a reason is refused with field details (OPS-01)`() {
        mockMvc
            .put("/api/v1/settings/delivery.expressFee") {
                header("Authorization", bearer(Role.ADMIN))
                contentType = MediaType.APPLICATION_JSON
                content = """{"value":"8900","reason":""}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("VALIDATION_FAILED") }
                jsonPath("$.details.fields.reason") { isNotEmpty() }
            }
    }

    @Test
    fun `an unknown setting is 404 in the shared error format`() {
        mockMvc
            .put("/api/v1/settings/no.such.key") {
                header("Authorization", bearer(Role.ADMIN))
                contentType = MediaType.APPLICATION_JSON
                content = """{"value":"1","reason":"x"}"""
            }.andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("NOT_FOUND") }
            }
    }

    @Test
    fun `the dev token endpoint does not exist unless switched on`() {
        mockMvc.get("/dev/tokens").andExpect { status { isNotFound() } }
    }
}
