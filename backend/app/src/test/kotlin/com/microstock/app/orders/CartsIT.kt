// Storefront carts and quotes against the seed stores. Rules: ORD-01, ORD-03, ORD-04, CAT-02, STF-02.

package com.microstock.app.orders

import com.microstock.app.AppIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post

class CartsIT : AppIntegrationTest() {
    private fun skuIds(slug: String): List<String> {
        val products = getJson("/api/v1/storefront/$slug", null)["products"]
        return (0 until products.size()).map { products[it]["id"].asString() }
    }

    @Test
    fun `the seed store page has a theme, a logo and product photos`() {
        val page = getJson("/api/v1/storefront/saffron-hearth", null)
        assertThat(page["theme"]["tokens"]["--color-primary"].asString()).isEqualTo("#9A3D17")
        assertThat(page["logoUrl"].asString()).endsWith(".webp")
        val products = page["products"]
        assertThat((0 until products.size()).all { products[it]["imageUrls"].size() == 1 && products[it]["description"].isString }).isTrue()
        mockMvc.get(page["logoUrl"].asString()).andExpect { status { isOk() } }
    }

    @Test
    fun `ORD-01 a cart holds one brand's products only`() {
        val own = skuIds("saffron-hearth").first()
        val other = skuIds("monsoon-mill").first()
        val cart = postJson("/api/v1/storefront/saffron-hearth/cart", """{"lines":[{"skuId":"$own","quantity":2}]}""", null)
        assertThat(cart["itemCount"].asInt()).isEqualTo(2)
        mockMvc
            .patch("/api/v1/carts/${cart["id"].asString()}") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"lines":[{"skuId":"$own","quantity":1},{"skuId":"$other","quantity":1}]}"""
            }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `CAT-02 an unverified brand has no cart`() {
        val (_, _, slug) = signUpBrand()
        mockMvc
            .post("/api/v1/storefront/$slug/cart") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"lines":[]}"""
            }.andExpect { status { isNotFound() } }
    }

    @Test
    fun `ORD-03 and ORD-04 the quote prices delivery by the brand's policy and refuses addresses outside every area`() {
        val sku = skuIds("monsoon-mill").first()
        val cart = postJson("/api/v1/storefront/monsoon-mill/cart", """{"lines":[{"skuId":"$sku","quantity":1}]}""", null)
        val id = cart["id"].asString()
        val sameDay = postJson("/api/v1/carts/$id/quote", """{"latitude":18.56,"longitude":73.78}""", null)
        assertThat(sameDay["serviceable"].asBoolean()).isTrue()
        assertThat(sameDay["areaName"].asString()).isEqualTo("Baner")
        assertThat(sameDay["deliveryFeePaise"].asLong()).isEqualTo(5900)
        assertThat(sameDay["totalPaise"].asLong()).isEqualTo(cart["itemsPaise"].asLong() + 5900)
        val express = postJson("/api/v1/carts/$id/quote", """{"deliveryOption":"EXPRESS"}""", null)
        assertThat(express["totalPaise"].asLong()).isEqualTo(cart["itemsPaise"].asLong() + 5900 + 9900)
        val far = postJson("/api/v1/carts/$id/quote", """{"latitude":18.52,"longitude":73.92}""", null)
        assertThat(far["serviceable"].asBoolean()).isFalse()
        assertThat(far["message"].asString()).contains("don't deliver")
    }
}
