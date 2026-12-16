// Sign-in through HTTP: phone OTP limits and staff single sign-on. Module: identity (module 1).
// Rules: IDN-01, IDN-05.

package com.microstock.app.identity

import com.microstock.app.AppIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

class SignInIT : AppIntegrationTest() {
    @Autowired lateinit var jdbc: JdbcClient

    private fun request(phone: String) =
        mockMvc.post("/api/v1/auth/otp/request") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"phone":"$phone","purpose":"CUSTOMER"}"""
        }

    private fun verify(
        challengeId: String,
        code: String,
    ) = mockMvc.post("/api/v1/auth/otp/verify") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"challengeId":"$challengeId","code":"$code"}"""
    }

    @Test
    fun `a customer signs in with a phone OTP and GET me shows the customer role`() {
        val bearer = signInWithOtp(randomPhone(), "CUSTOMER")
        val me = getJson("/api/v1/me", bearer)
        assertThat(texts(me["roles"])).containsExactly("customer")
        assertThat(texts(me["permissions"])).contains("orders:own:read")
    }

    @Test
    fun `an OTP allows at most 5 attempts, then even the right code is refused (IDN-01)`() {
        val requested = postJson("/api/v1/auth/otp/request", """{"phone":"${randomPhone()}","purpose":"CUSTOMER"}""", null)
        val id = requested["challengeId"].asString()
        val code = requested["devCode"].asString()
        val wrong = if (code == "000000") "111111" else "000000"
        repeat(5) { verify(id, wrong).andExpect { jsonPath("$.code") { value("OTP_INVALID") } } }
        verify(id, code).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("OTP_EXPIRED") }
        }
    }

    @Test
    fun `an OTP can be used only once (IDN-01)`() {
        val requested = postJson("/api/v1/auth/otp/request", """{"phone":"${randomPhone()}","purpose":"CUSTOMER"}""", null)
        verify(requested["challengeId"].asString(), requested["devCode"].asString()).andExpect { status { isOk() } }
        verify(
            requested["challengeId"].asString(),
            requested["devCode"].asString(),
        ).andExpect { jsonPath("$.code") { value("OTP_EXPIRED") } }
    }

    @Test
    fun `an OTP is valid for 5 minutes (IDN-01)`() {
        val requested = postJson("/api/v1/auth/otp/request", """{"phone":"${randomPhone()}","purpose":"CUSTOMER"}""", null)
        val validFor =
            jdbc
                .sql("SELECT extract(epoch FROM expires_at - created_at) FROM otp_challenges WHERE id = CAST(:id AS uuid)")
                .param("id", requested["challengeId"].asString())
                .query(Double::class.java)
                .single()
        assertThat(validFor).isBetween(299.0, 301.0)
    }

    @Test
    fun `OTP requests are rate-limited per phone number (IDN-01)`() {
        val phone = randomPhone()
        repeat(5) { request(phone).andExpect { status { isOk() } } }
        request(phone).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("OTP_RATE_LIMITED") }
        }
        request(randomPhone()).andExpect { status { isOk() } }
    }

    @Test
    fun `a malformed phone number is refused in plain language`() {
        request("12345").andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value("Please enter a 10-digit mobile number.") }
        }
    }

    @Test
    fun `staff sign in through SSO and get the roles listed in staff_users (IDN-05)`() {
        val me = getJson("/api/v1/me", staffBearer("admin@microstock.example"))
        assertThat(texts(me["roles"])).containsExactly("admin")
        assertThat(me["email"].asString()).isEqualTo("admin@microstock.example")
    }

    @Test
    fun `an SSO identity that is not on the staff list is refused (IDN-05)`() {
        mockMvc
            .post("/api/v1/auth/staff/sso") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"provider":"DEV","idToken":"dev:someone@elsewhere.example"}"""
            }.andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("SSO_REJECTED") }
            }
    }

    @Test
    fun `an SSO provider that is not configured refuses every token (IDN-05)`() {
        mockMvc
            .post("/api/v1/auth/staff/sso") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"provider":"GOOGLE","idToken":"eyJhbGciOiJSUzI1NiJ9.e30.c2ln"}"""
            }.andExpect { jsonPath("$.code") { value("SSO_REJECTED") } }
    }

    @Test
    fun `no staff passwords are stored, so staff_users has no password column (IDN-05)`() {
        val columns =
            jdbc
                .sql("SELECT column_name FROM information_schema.columns WHERE table_name = 'staff_users'")
                .query { rs, _ -> rs.getString(1) }
                .list()
        assertThat(columns).isNotEmpty().noneMatch { it.contains("password") || it.contains("secret") || it.contains("hash") }
    }

    @Test
    fun `staff tokens can't be refreshed, staff sign in again through SSO (IDN-05)`() {
        mockMvc.post("/api/v1/auth/refresh") { header("Authorization", staffBearer()) }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `GET me needs a token`() {
        mockMvc.get("/api/v1/me").andExpect { status { isUnauthorized() } }
    }
}
