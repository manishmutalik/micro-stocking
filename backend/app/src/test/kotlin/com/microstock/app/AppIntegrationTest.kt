// Base class for whole-backend integration tests: Postgres + PostGIS and Redis in containers, plus
// helpers that sign in through the real endpoints (OTP with the test profile's echoed code, staff SSO
// with dev tokens).

package com.microstock.app

import com.microstock.catalogue.api.BrandCheck
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.auth.TokenIssuer
import com.microstock.shared.api.ids.UserId
import com.microstock.shared.api.seed.PunePilotSeed
import com.redis.testcontainers.RedisContainer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import kotlin.random.Random

/** Boots the full backend against real Postgres and Redis. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AppIntegrationTest.Containers::class)
abstract class AppIntegrationTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var tokens: TokenIssuer

    @Autowired lateinit var objectMapper: ObjectMapper

    /** A bearer header for a user with [roles]. */
    fun bearer(vararg roles: Role): String = "Bearer " + tokens.issue(AuthenticatedUser(UserId.new(), roles.toSet())).token

    /** The text values of a JSON array, or of [field] in each element. */
    fun texts(
        array: JsonNode,
        field: String? = null,
    ): List<String> = array.toList().map { (if (field == null) it else it[field]).asString() }

    /** A fresh random Indian mobile number, so tests never share a phone (or its OTP rate limit). */
    fun randomPhone(): String = "9" + (1..9).joinToString("") { Random.nextInt(10).toString() }

    /** Signs in through the real OTP endpoints (the test profile echoes the code) and returns a bearer header. */
    fun signInWithOtp(
        phone: String,
        purpose: String,
    ): String {
        val requested = postJson("/api/v1/auth/otp/request", """{"phone":"$phone","purpose":"$purpose"}""", null)
        val body = """{"challengeId":"${requested["challengeId"].asString()}","code":"${requested["devCode"].asString()}"}"""
        return "Bearer " + postJson("/api/v1/auth/otp/verify", body, null)["token"].asString()
    }

    /** Signs a seeded staff member in through `POST /auth/staff/sso` with a dev token (test profile only). */
    fun staffBearer(email: String = "ops@microstock.example"): String =
        "Bearer " + postJson("/api/v1/auth/staff/sso", """{"provider":"DEV","idToken":"dev:$email"}""", null)["token"].asString()

    /** Re-issues [bearer]'s token so it carries a newly created brand or stockist scope. */
    fun refreshed(bearer: String): String = "Bearer " + postJson("/api/v1/auth/refresh", "", bearer)["token"].asString()

    /** POSTs JSON (with any extra [headers]), expects 2xx, returns the parsed body. */
    fun postJson(
        path: String,
        body: String,
        bearer: String?,
        headers: Map<String, String> = emptyMap(),
    ): JsonNode {
        val result =
            mockMvc
                .post(path) {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    bearer?.let { header("Authorization", it) }
                    headers.forEach { (name, value) -> header(name, value) }
                }.andExpect { status { is2xxSuccessful() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString.ifBlank { "{}" })
    }

    /** PATCHes JSON, expects 2xx, returns the parsed body. */
    fun patchJson(
        path: String,
        body: String,
        bearer: String,
    ): JsonNode {
        val result =
            mockMvc
                .patch(path) {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    header("Authorization", bearer)
                }.andExpect { status { is2xxSuccessful() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)
    }

    /** GETs JSON, expects 200, returns the parsed body. */
    fun getJson(
        path: String,
        bearer: String?,
    ): JsonNode {
        val result =
            mockMvc
                .get(path) { bearer?.let { header("Authorization", it) } }
                .andExpect { status { isOk() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)
    }

    /** Uploads [bytes] as the multipart part `file` with PUT, expects 2xx, returns the parsed body. */
    fun uploadPut(
        path: String,
        bytes: ByteArray,
        contentType: String,
        bearer: String,
    ): JsonNode {
        val result =
            mockMvc
                .multipart(HttpMethod.PUT, path) {
                    file(MockMultipartFile("file", "document.png", contentType, bytes))
                    header("Authorization", bearer)
                }.andExpect { status { is2xxSuccessful() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)
    }

    /** A new brand signed up by a new brand user; returns (brand-scoped bearer, brand ID, slug). */
    fun signUpBrand(plan: String = "STOREFRONT"): Triple<String, String, String> {
        val user = signInWithOtp(randomPhone(), "BRAND")
        val slug = "test-brand-${Random.nextInt(1_000_000)}"
        val body =
            """
            {"legalName":"Test Foods LLP","displayName":"Test Foods","slug":"$slug","cityId":"${PunePilotSeed.CITY_PUNE}",
             "gstin":"27abcde1234f1z5","fssaiLicence":"1150 0000 0000 99","contactName":"Test Owner",
             "bankAccountName":"Test Foods LLP","bankIfsc":"hdfc0001234","bankAccountNumber":"001234567890","plan":"$plan"}
            """.trimIndent()
        val brand = postJson("/api/v1/brands", body, user)
        return Triple(refreshed(user), brand["id"].asString(), slug)
    }

    /** Uploads the three brand documents, then ops approve each check and the brand (CAT-02). */
    fun uploadAndApproveBrand(
        bearer: String,
        brandId: String,
    ) {
        BrandCheck.entries.forEach { uploadPut("/api/v1/brands/$brandId/documents/$it", PNG, "image/png", bearer) }
        val ops = staffBearer()
        BrandCheck.entries.forEach {
            patchJson("/api/v1/brands/$brandId/verification", """{"check":"$it","decision":"APPROVE","reason":"Checked"}""", ops)
        }
        patchJson("/api/v1/brands/$brandId/verification", """{"decision":"APPROVE","reason":"All three checks passed"}""", ops)
    }

    /** Containers shared by every test class. */
    @TestConfiguration(proxyBeanMethods = false)
    class Containers {
        @Bean
        @ServiceConnection
        fun postgres(): PostgreSQLContainer =
            PostgreSQLContainer(DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"))

        @Bean
        @ServiceConnection(name = "redis")
        fun redis(): RedisContainer = RedisContainer(DockerImageName.parse("redis:7-alpine"))
    }

    companion object {
        /** A tiny valid PNG, used as a document photo. */
        val PNG: ByteArray =
            java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            )
    }
}
