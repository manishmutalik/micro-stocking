// A brand user can't read or change another brand's data through any endpoint.
// Modules: identity (1), catalogue (2). Rules: IDN-03 (acceptance of module 1), BRP-01.

package com.microstock.app.catalogue

import com.microstock.app.AppIntegrationTest
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.request
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

class BrandDataIsolationIT : AppIntegrationTest() {
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    lateinit var mappings: RequestMappingHandlerMapping

    private val otherBrand = PunePilotSeed.BRAND_SAFFRON_HEARTH.toString()
    private val otherSku =
        java.util.UUID
            .nameUUIDFromBytes("sku:8900000000011".toByteArray())
            .toString()

    /** Every brand-scoped route, called with another brand's IDs. Keep in sync with the guard test below. */
    private val probes: List<Triple<HttpMethod, String, String?>> =
        listOf(
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand", null),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/documents/GST_REGISTRATION", null),
            Triple(HttpMethod.PUT, "/api/v1/brands/$otherBrand/documents/GST_REGISTRATION", "multipart"),
            Triple(HttpMethod.PATCH, "/api/v1/brands/$otherBrand/verification", """{"decision":"REJECT","reason":"x"}"""),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/plan-change", """{"plan":"FULFIL"}"""),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/skus", null),
            Triple(
                HttpMethod.POST,
                "/api/v1/brands/$otherBrand/skus",
                """
                {"name":"X","packSize":"1","mrpPaise":100,"sellingPricePaise":100,
                 "weightGrams":1,"shelfLifeMonths":12,"barcode":"x1"}
                """.trimIndent(),
            ),
            Triple(HttpMethod.PATCH, "/api/v1/skus/$otherSku", """{"sellingPricePaise":1}"""),
            Triple(HttpMethod.POST, "/api/v1/skus/$otherSku/images", "multipart"),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/storefront", null),
            Triple(HttpMethod.PUT, "/api/v1/brands/$otherBrand/storefront", """{"primaryColour":"#2F6B4F"}"""),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/storefront/logo", "multipart"),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/storefront/banner", "multipart"),
            Triple(HttpMethod.GET, "/api/v1/brands", null),
            // Inventory (step 3)
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/stock", null),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/inbound-notes", null),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/inbound-split?skuId=$otherSku&units=24&unitsPerCarton=24", null),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/return-requests", null),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/return-requests", """{"skuId":"$otherSku","units":1,"reason":"x"}"""),
            Triple(
                HttpMethod.POST,
                "/api/v1/inbound-notes",
                """
                {"brandId":"$otherBrand","stockistId":"${PunePilotSeed.STOCKIST_1}","lines":[{"skuId":"$otherSku","units":1,
                 "unitsPerCarton":1,"batchNumber":"X","expiryDate":"2030-01-01"}]}
                """.trimIndent(),
            ),
            // Orders (step 4)
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/orders", null),
            // Shopify (step 7)
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/shopify", null),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/shopify/link-code", ""),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/shopify/variants", null),
            Triple(
                HttpMethod.PUT,
                "/api/v1/brands/$otherBrand/shopify/variants/mapping",
                """{"variantGid":"gid://shopify/ProductVariant/1"}""",
            ),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/shopify/products/sync", ""),
            Triple(HttpMethod.PUT, "/api/v1/brands/$otherBrand/shopify/delivery-options", """{"offerSameDay":true,"offerExpress":true}"""),
            Triple(HttpMethod.POST, "/api/v1/brands/$otherBrand/shopify/stock/push", ""),
            // Billing (step 8)
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/statements", null),
            Triple(HttpMethod.GET, "/api/v1/brands/$otherBrand/statements/$otherSku", null),
        )

    @Test
    fun `a brand user can't read or change another brand's data through any endpoint (IDN-03)`() {
        val (ownBrandUser, _, _) = signUpBrand()
        probes.forEach { (method, path, body) ->
            val status = call(method, path, body, ownBrandUser)
            assertThat(status).describedAs("$method $path").isIn(403, 404)
        }
    }

    @Test
    fun `a brand user's team list holds only their own brand's members (IDN-03)`() {
        val (ownBrandUser, ownBrandId, _) = signUpBrand()
        val team = getJson("/api/v1/brand-users", ownBrandUser)
        assertThat(texts(team, "brandId")).containsOnly(ownBrandId)
    }

    @Test
    fun `every brand-scoped route is covered by the isolation probe list`() {
        val probed = probes.map { it.first.name() to normalise(it.second) }.toSet()
        val brandRoutes =
            mappings.handlerMethods.keys
                .flatMap { info ->
                    val methods = info.methodsCondition.methods.map { it.name }
                    info.patternValues
                        .filter { it.startsWith("/api/v1/brands/{") || it.startsWith("/api/v1/skus/{") || it == "/api/v1/brands" }
                        .flatMap { pattern -> methods.map { it to normalise(pattern) } }
                }.filterNot { it == ("POST" to "/api/v1/brands") } // sign-up creates a new brand
        assertThat(probed).containsAll(brandRoutes)
    }

    private fun normalise(path: String) =
        path
            .substringBefore("?")
            .replace(Regex("\\{[^}]+}"), "*")
            .replace(otherBrand, "*")
            .replace(otherSku, "*")
            .replace(Regex("/(GST_REGISTRATION|FSSAI_LICENCE|BANK_ACCOUNT)$"), "/*")

    private fun call(
        method: HttpMethod,
        path: String,
        body: String?,
        bearer: String,
    ): Int {
        val result =
            if (body == "multipart") {
                mockMvc.multipart(method, path) {
                    file(MockMultipartFile("file", "x.png", "image/png", PNG))
                    header("Authorization", bearer)
                }
            } else {
                mockMvc.request(method, path) {
                    header("Authorization", bearer)
                    body?.let {
                        contentType = MediaType.APPLICATION_JSON
                        content = it
                    }
                }
            }
        return result.andReturn().response.status
    }
}
