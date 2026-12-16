// Brand themes for the Storefront: fonts, derived tones and the readability check.
// Module: catalogue (module 2). Rules: CAT-06 (brand colours and font as versioned design tokens),
// CAT-07 (4.5:1 text contrast, automatic tone choice, fallback to the default theme).

package com.microstock.catalogue.domain

import com.microstock.shared.api.errors.ValidationException

/**
 * Fonts a brand may choose (CAT-06: "one font from an approved list"). Hindi and Marathi text
 * falls back to Noto Sans Devanagari whichever font is chosen.
 * TODO(confirm): the handover doesn't name the list; these four follow the B4 design's four font tiles.
 *
 * @property family CSS font family name, as served by Google Fonts
 */
enum class ApprovedFont(
    val family: String,
) {
    PLUS_JAKARTA_SANS("Plus Jakarta Sans"),
    FRAUNCES("Fraunces"),
    LORA("Lora"),
    DM_SANS("DM Sans"),
    ;

    /** The CSS `font-family` value, with the Devanagari fallback. */
    val cssStack: String get() = """"$family", "Noto Sans Devanagari", system-ui, sans-serif"""

    companion object {
        /** The design system's own font, used by the default theme. */
        val DEFAULT = PLUS_JAKARTA_SANS

        /** Parses a font name. @throws ValidationException if it is not on the approved list */
        fun parse(name: String): ApprovedFont =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) || it.family.equals(name, ignoreCase = true) }
                ?: throw ValidationException(
                    "Choose one of these fonts: ${entries.joinToString { it.family }}.",
                    mapOf("field" to "font", "allowed" to entries.map { it.name }),
                )
    }
}

/**
 * The four tones derived from one brand colour (CAT-06).
 *
 * @property fill the brand colour itself, for buttons, the header and selected states
 * @property onFill text and icons on [fill]
 * @property tint a soft background of the same hue
 * @property onTint text on [tint], and brand-coloured text (links) on the page background
 */
data class TonePalette(
    val fill: Rgb,
    val onFill: Rgb,
    val tint: Rgb,
    val onTint: Rgb,
)

/**
 * A derived theme.
 *
 * @property tokens CSS variables, e.g. `--color-primary` → `#2F6B4F`, ready to inline server-side (STF-06)
 * @property readable every text/background pair reaches 4.5:1 (always true after fallback)
 * @property adjusted a darker or lighter text tone was picked instead of the usual deep tone
 * @property fellBackToDefault no readable combination existed, so the default theme is used (CAT-07)
 * @property notes short plain-language notes for the brand's preview
 */
data class DerivedTheme(
    val primary: TonePalette,
    val accent: TonePalette,
    val font: ApprovedFont,
    val tokens: Map<String, String>,
    val readable: Boolean,
    val adjusted: Boolean,
    val fellBackToDefault: Boolean,
    val notes: List<String>,
)

/**
 * Turns a brand's colours and font into a readable theme.
 *
 * @param toneRange lightness range searched for text tones; the full range by default (tests narrow it
 *   to prove the fallback)
 */
class BrandThemeDeriver(
    private val toneRange: ClosedFloatingPointRange<Double> = 0.0..1.0,
) {
    /**
     * Derives a theme from [primaryHex], an optional [accentHex] (the primary is reused when absent)
     * and [font].
     *
     * CAT-06: each colour gets a tint, a fill and a text tone. CAT-07: every text tone must reach 4.5:1
     * against what it sits on; if the usual deep tone fails, the nearest darker or lighter tone that
     * passes is picked and a note explains it; if none passes, the default theme is used instead.
     *
     * @throws ValidationException if a colour is not a hex code
     */
    fun derive(
        primaryHex: String,
        accentHex: String?,
        font: ApprovedFont,
    ): DerivedTheme {
        val primaryFill = Rgb.parse(primaryHex, "primaryColour")
        val accentFill = accentHex?.takeIf { it.isNotBlank() }?.let { Rgb.parse(it, "accentColour") } ?: primaryFill
        val primary = palette(primaryFill)
        val accent = palette(accentFill)
        if (primary == null || accent == null) {
            return default(
                font,
                listOf("We couldn't find readable text colours for these brand colours, so your store uses the default theme."),
            )
        }
        val notes = mutableListOf<String>()
        val accentGiven = !accentHex.isNullOrBlank()
        val adjusted = noteAdjustments("primary", primary.second, notes) or (accentGiven && noteAdjustments("accent", accent.second, notes))
        return DerivedTheme(primary.first, accent.first, font, tokens(primary.first, accent.first, font), true, adjusted, false, notes)
    }

    /** The design system's lavender theme with the given font (used when CAT-07 can't be met). */
    fun default(
        font: ApprovedFont,
        notes: List<String> = emptyList(),
    ): DerivedTheme =
        DerivedTheme(DEFAULT_PALETTE, DEFAULT_PALETTE, font, tokens(DEFAULT_PALETTE, DEFAULT_PALETTE, font), true, false, true, notes)

    private enum class Shift { NONE, DARKER, LIGHTER }

    private fun palette(fill: Rgb): Pair<TonePalette, Shift>? {
        // A soft background of the same hue, like the design system's tints.
        val tint = fill.mix(Rgb.WHITE, TINT_WHITE_SHARE)
        val preferred = fill.withLightness(DEEP_LIGHTNESS.coerceIn(toneRange))
        val onFill = nearestReadableTone(fill, preferred.toHsl().l) { it.contrast(fill) >= MIN_CONTRAST } ?: return null
        val onTint =
            nearestReadableTone(fill, preferred.toHsl().l) {
                it.contrast(tint) >= MIN_CONTRAST && it.contrast(SURFACE) >= MIN_CONTRAST && it.contrast(Rgb.WHITE) >= MIN_CONTRAST
            } ?: return null
        val shift =
            when {
                onFill == preferred -> Shift.NONE
                onFill.luminance > preferred.luminance -> Shift.LIGHTER
                else -> Shift.DARKER
            }
        return TonePalette(fill, onFill, tint, onTint) to shift
    }

    // Walks outwards from [startLightness] in small steps, darker and lighter alternately, and returns
    // the first tone of the same hue that satisfies [readable]: the smallest change that stays readable.
    private fun nearestReadableTone(
        fill: Rgb,
        startLightness: Double,
        readable: (Rgb) -> Boolean,
    ): Rgb? {
        var offset = 0.0
        while (offset <= 1.0) {
            listOf(startLightness - offset, startLightness + offset)
                .filter { it in toneRange }
                .map(fill::withLightness)
                .firstOrNull(readable)
                ?.let { return it }
            offset += LIGHTNESS_STEP
        }
        return null
    }

    private fun noteAdjustments(
        name: String,
        shift: Shift,
        notes: MutableList<String>,
    ): Boolean {
        when (shift) {
            Shift.NONE -> return false
            Shift.DARKER -> notes += "Text on your $name colour uses a darker tone so it stays easy to read."
            Shift.LIGHTER -> notes += "Text on your $name colour uses a lighter tone so it stays easy to read."
        }
        return true
    }

    private fun tokens(
        primary: TonePalette,
        accent: TonePalette,
        font: ApprovedFont,
    ): Map<String, String> =
        linkedMapOf(
            "--color-primary" to primary.fill.hex,
            "--color-on-primary" to primary.onFill.hex,
            "--color-primary-tint" to primary.tint.hex,
            "--color-on-primary-tint" to primary.onTint.hex,
            "--color-accent" to accent.fill.hex,
            "--color-on-accent" to accent.onFill.hex,
            "--color-accent-tint" to accent.tint.hex,
            "--color-on-accent-tint" to accent.onTint.hex,
            "--font-brand" to font.cssStack,
        )

    companion object {
        /** CAT-07: text on any brand colour must reach at least 4.5:1 (WCAG AA for body text). */
        const val MIN_CONTRAST = 4.5

        // Design ratios, not business numbers: tints are 85% white like the design system's tints,
        // the usual text tone is a deep shade (25% lightness), and tones are searched in 1% steps.
        private const val TINT_WHITE_SHARE = 0.85
        private const val DEEP_LIGHTNESS = 0.25
        private const val LIGHTNESS_STEP = 0.01

        /** The page background (`surface` in packages/ui tokens). */
        private val SURFACE = Rgb.parse("#FAF7F2")

        /** The default lavender theme, from packages/ui tokens (primary, on-primary, primary-tint). */
        val DEFAULT_PALETTE =
            TonePalette(
                fill = Rgb.parse("#C9BEF2"),
                onFill = Rgb.parse("#2E2466"),
                tint = Rgb.parse("#EEEAFB"),
                onTint = Rgb.parse("#2E2466"),
            )
    }
}
