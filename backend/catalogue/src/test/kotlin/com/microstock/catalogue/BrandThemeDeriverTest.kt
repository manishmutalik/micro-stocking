// Unit and property tests for brand themes. Module: catalogue (module 2). Rules: CAT-06, CAT-07.

package com.microstock.catalogue

import com.microstock.catalogue.domain.ApprovedFont
import com.microstock.catalogue.domain.BrandThemeDeriver
import com.microstock.catalogue.domain.Rgb
import com.microstock.catalogue.domain.TonePalette
import net.jqwik.api.ForAll
import net.jqwik.api.Property
import net.jqwik.api.constraints.IntRange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class BrandThemeDeriverTest {
    private val deriver = BrandThemeDeriver()
    private val surface = Rgb.parse("#FAF7F2")

    private fun assertReadable(p: TonePalette) {
        assertThat(p.onFill.contrast(p.fill)).isGreaterThanOrEqualTo(4.5)
        assertThat(p.onTint.contrast(p.tint)).isGreaterThanOrEqualTo(4.5)
        assertThat(p.onTint.contrast(surface)).isGreaterThanOrEqualTo(4.5)
        assertThat(p.onTint.contrast(Rgb.WHITE)).isGreaterThanOrEqualTo(4.5)
    }

    @Property(tries = 300)
    fun `text on any brand colour reaches at least 4,5 to 1 (CAT-07)`(
        @ForAll @IntRange(min = 0, max = 255) r: Int,
        @ForAll @IntRange(min = 0, max = 255) g: Int,
        @ForAll @IntRange(min = 0, max = 255) b: Int,
    ) {
        val theme = deriver.derive(Rgb(r, g, b).hex, null, ApprovedFont.DEFAULT)
        assertThat(theme.readable).isTrue()
        assertReadable(theme.primary)
        assertReadable(theme.accent)
    }

    @Test
    fun `each colour gets a tint, a fill and a text tone, stored as CSS variables with the font (CAT-06)`() {
        val theme = deriver.derive("#2F6B4F", "#F3E7C9", ApprovedFont.FRAUNCES)
        assertThat(theme.tokens.keys).containsExactly(
            "--color-primary",
            "--color-on-primary",
            "--color-primary-tint",
            "--color-on-primary-tint",
            "--color-accent",
            "--color-on-accent",
            "--color-accent-tint",
            "--color-on-accent-tint",
            "--font-brand",
        )
        assertThat(theme.tokens["--color-primary"]).isEqualTo("#2F6B4F")
        assertThat(theme.tokens["--color-accent"]).isEqualTo("#F3E7C9")
        assertThat(theme.tokens["--font-brand"]).startsWith("\"Fraunces\"")
        assertThat(theme.primary.tint.luminance).isGreaterThan(theme.primary.fill.luminance)
    }

    @Test
    fun `a dark brand colour gets a lighter text tone and a short note (CAT-07)`() {
        val theme = deriver.derive("#2F6B4F", null, ApprovedFont.DEFAULT)
        assertThat(theme.adjusted).isTrue()
        assertThat(theme.primary.onFill.luminance).isGreaterThan(theme.primary.fill.luminance)
        assertThat(theme.notes.single()).contains("lighter tone")
    }

    @Test
    fun `a pastel brand colour keeps the usual deep text tone with no note (CAT-07)`() {
        val theme = deriver.derive("#C9BEF2", null, ApprovedFont.DEFAULT)
        assertThat(theme.adjusted).isFalse()
        assertThat(theme.notes).isEmpty()
    }

    @Test
    fun `with no readable combination the default theme is used (CAT-07)`() {
        // Only mid tones allowed: no text tone can reach 4.5:1 on a mid grey, so the default theme is used.
        val narrow = BrandThemeDeriver(toneRange = 0.45..0.55)
        val theme = narrow.derive("#808080", null, ApprovedFont.LORA)
        assertThat(theme.fellBackToDefault).isTrue()
        assertThat(theme.tokens["--color-primary"]).isEqualTo("#C9BEF2")
        assertThat(theme.tokens["--font-brand"]).contains("Lora")
        assertThat(theme.notes.single()).contains("default theme")
    }

    @Test
    fun `contrast maths matches WCAG reference values`() {
        assertThat(Rgb.parse("#000000").contrast(Rgb.WHITE)).isEqualTo(21.0)
        assertThat(Rgb.parse("#2E2466").contrast(Rgb.parse("#C9BEF2"))).isGreaterThan(4.5)
        assertThat(Rgb.parse("777777").contrast(Rgb.WHITE)).isBetween(4.47, 4.49)
    }

    @Test
    fun `only fonts from the approved list are accepted (CAT-06)`() {
        assertThat(ApprovedFont.parse("Fraunces")).isEqualTo(ApprovedFont.FRAUNCES)
        assertThat(ApprovedFont.parse("dm_sans")).isEqualTo(ApprovedFont.DM_SANS)
        org.assertj.core.api.Assertions
            .assertThatThrownBy { ApprovedFont.parse("Comic Sans") }
            .isInstanceOf(com.microstock.shared.api.errors.ValidationException::class.java)
    }
}
