// Storefront page settings and brand themes through HTTP. Module: catalogue (module 2).
// Rules: CAT-04 (delivery-fee policy), CAT-06 (themes as versioned tokens), CAT-07 (readability).

package com.microstock.app.catalogue

import com.microstock.app.AppIntegrationTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.put

class StorefrontSettingsIT : AppIntegrationTest() {
    private fun save(
        bearer: String,
        brandId: String,
        body: String,
    ) = mockMvc.put("/api/v1/brands/$brandId/storefront") {
        contentType = MediaType.APPLICATION_JSON
        header("Authorization", bearer)
        content = body
    }

    @Test
    fun `saving brand colours returns design tokens and a contrast check, and bumps the theme version (CAT-06, CAT-07)`() {
        val (bearer, brandId, _) = signUpBrand()
        val first =
            objectMapper.readTree(
                save(bearer, brandId, """{"primaryColour":"#2F6B4F","accentColour":"#F3E7C9","font":"FRAUNCES"}""")
                    .andExpect { status { isOk() } }
                    .andReturn()
                    .response.contentAsString,
            )
        assertThat(first["theme"]["version"].asInt()).isEqualTo(1)
        assertThat(first["theme"]["tokens"]["--color-primary"].asString()).isEqualTo("#2F6B4F")
        assertThat(first["theme"]["tokens"]["--font-brand"].asString()).contains("Fraunces")
        assertThat(first["contrast"]["readable"].asBoolean()).isTrue()
        // Deep forest green can't carry deep text, so a lighter text tone is picked and explained.
        assertThat(first["contrast"]["adjusted"].asBoolean()).isTrue()
        assertThat(first["contrast"]["notes"][0].asString()).contains("lighter tone")

        save(bearer, brandId, """{"primaryColour":"#2F6B4F","accentColour":"#F3E7C9","font":"FRAUNCES","story":"Hello"}""")
            .andExpect { jsonPath("$.theme.version") { value(1) } }
        save(bearer, brandId, """{"primaryColour":"#B5D3BD","font":"LORA"}""").andExpect { jsonPath("$.theme.version") { value(2) } }
    }

    @Test
    fun `a font outside the approved list is refused (CAT-06)`() {
        val (bearer, brandId, _) = signUpBrand()
        save(bearer, brandId, """{"primaryColour":"#2F6B4F","font":"COMIC_SANS"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.details.field") { value("font") }
        }
    }

    @Test
    fun `the delivery-fee policy is one of the three allowed policies (CAT-04)`() {
        val (bearer, brandId, _) = signUpBrand()
        save(bearer, brandId, """{"primaryColour":"#2F6B4F","deliveryFeePolicy":"ABSORB_ABOVE","absorbAbovePaise":49900}""")
            .andExpect {
                status { isOk() }
                jsonPath("$.deliveryFeePolicy") { value("ABSORB_ABOVE") }
                jsonPath("$.absorbAbovePaise") { value(49900) }
            }
        save(bearer, brandId, """{"primaryColour":"#2F6B4F","deliveryFeePolicy":"ABSORB_ABOVE"}""").andExpect { status { isBadRequest() } }
        save(bearer, brandId, """{"primaryColour":"#2F6B4F","deliveryFeePolicy":"HALF_AND_HALF"}""").andExpect { status { isBadRequest() } }
    }

    @Test
    fun `a verified brand's public page carries its theme tokens (CAT-06, STF-06)`() {
        val (bearer, brandId, slug) = signUpBrand()
        save(bearer, brandId, """{"primaryColour":"#2F6B4F"}""").andExpect { status { isOk() } }
        uploadAndApproveBrand(bearer, brandId)
        val page = getJson("/api/v1/storefront/$slug", null)
        assertThat(page["theme"]["tokens"]["--color-primary"].asString()).isEqualTo("#2F6B4F")
    }
}
