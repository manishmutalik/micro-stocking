// Colour arithmetic for brand themes: parsing, WCAG contrast, tints and same-hue tones.
// Module: catalogue (module 2). Rules: CAT-06 (derived tones), CAT-07 (4.5:1 contrast).

package com.microstock.catalogue.domain

import com.microstock.shared.api.errors.ValidationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** An sRGB colour with 0–255 channels. Same maths as `packages/ui/src/contrast.ts`, so web and backend agree. */
data class Rgb(
    val r: Int,
    val g: Int,
    val b: Int,
) {
    init {
        require(listOf(r, g, b).all { it in 0..MAX }) { "Channels must be 0-255" }
    }

    /** `#RRGGBB`, upper case. */
    val hex: String get() = "#%02X%02X%02X".format(r, g, b)

    /** WCAG relative luminance, 0 (black) to 1 (white). */
    val luminance: Double get() {
        fun channel(c: Int): Double {
            val s = c / MAX.toDouble()
            return if (s <= LINEAR_LIMIT) s / LINEAR_DIVISOR else ((s + GAMMA_OFFSET) / (1 + GAMMA_OFFSET)).pow(GAMMA)
        }
        return RED_WEIGHT * channel(r) + GREEN_WEIGHT * channel(g) + BLUE_WEIGHT * channel(b)
    }

    /** WCAG contrast ratio with [other], from 1 to 21. */
    fun contrast(other: Rgb): Double {
        val light = max(luminance, other.luminance)
        val dark = min(luminance, other.luminance)
        return (light + FLARE) / (dark + FLARE)
    }

    /** This colour mixed with [other]; [otherShare] 0 keeps this colour, 1 gives [other]. */
    fun mix(
        other: Rgb,
        otherShare: Double,
    ): Rgb {
        fun blend(
            a: Int,
            b: Int,
        ) = (a + (b - a) * otherShare).roundToInt().coerceIn(0, MAX)
        return Rgb(blend(r, other.r), blend(g, other.g), blend(b, other.b))
    }

    /** Hue (0–360), saturation and lightness (0–1). */
    fun toHsl(): Hsl {
        val rf = r / MAX.toDouble()
        val gf = g / MAX.toDouble()
        val bf = b / MAX.toDouble()
        val high = maxOf(rf, gf, bf)
        val low = minOf(rf, gf, bf)
        val lightness = (high + low) / 2
        val delta = high - low
        if (delta == 0.0) return Hsl(0.0, 0.0, lightness)
        val saturation = delta / (1 - abs(2 * lightness - 1))
        val hue =
            when (high) {
                rf -> HUE_SECTOR * (((gf - bf) / delta).mod(SECTORS))
                gf -> HUE_SECTOR * ((bf - rf) / delta + 2)
                else -> HUE_SECTOR * ((rf - gf) / delta + 4)
            }
        return Hsl(hue, saturation.coerceIn(0.0, 1.0), lightness)
    }

    /** The same hue and saturation at [lightness] (0 black – 1 white): a darker or lighter tone. */
    fun withLightness(lightness: Double): Rgb = toHsl().copy(l = lightness.coerceIn(0.0, 1.0)).toRgb()

    companion object {
        /** White, for tints and contrast checks. */
        val WHITE = Rgb(MAX, MAX, MAX)

        private val HEX = Regex("^#?([0-9a-fA-F]{6})$")

        /**
         * Parses `#RRGGBB` (the `#` is optional).
         *
         * @param field the request field, for the error details
         * @throws ValidationException if the text is not a 6-digit hex colour
         */
        fun parse(
            text: String,
            field: String = "colour",
        ): Rgb {
            val digits =
                HEX.find(text.trim())?.groupValues?.get(1) ?: throw ValidationException(
                    "Colours should be hex codes like #2F6B4F.",
                    mapOf("field" to field),
                )
            val value = digits.toInt(HEX_RADIX)
            return Rgb((value shr RED_SHIFT) and MAX, (value shr GREEN_SHIFT) and MAX, value and MAX)
        }

        private const val MAX = 255
        private const val HEX_RADIX = 16
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8

        // WCAG 2.x relative luminance and contrast constants.
        private const val LINEAR_LIMIT = 0.03928
        private const val LINEAR_DIVISOR = 12.92
        private const val GAMMA_OFFSET = 0.055
        private const val GAMMA = 2.4
        private const val RED_WEIGHT = 0.2126
        private const val GREEN_WEIGHT = 0.7152
        private const val BLUE_WEIGHT = 0.0722
        private const val FLARE = 0.05
        private const val HUE_SECTOR = 60.0
        private const val SECTORS = 6.0
    }
}

/** A colour as hue (degrees), saturation and lightness (0–1). */
data class Hsl(
    val h: Double,
    val s: Double,
    val l: Double,
) {
    /** Back to sRGB. */
    fun toRgb(): Rgb {
        val chroma = (1 - abs(2 * l - 1)) * s
        val sector = h / SECTOR_DEGREES
        val x = chroma * (1 - abs(sector.mod(2.0) - 1))
        val (r1, g1, b1) =
            // The colour wheel in six 60° sectors: red→yellow, yellow→green, … magenta→red.
            listOf(
                Triple(chroma, x, 0.0),
                Triple(x, chroma, 0.0),
                Triple(0.0, chroma, x),
                Triple(0.0, x, chroma),
                Triple(x, 0.0, chroma),
                Triple(chroma, 0.0, x),
            ).let { it[sector.toInt().coerceIn(0, it.lastIndex)] }
        val m = l - chroma / 2

        fun channel(v: Double) = ((v + m) * CHANNEL_MAX).roundToInt().coerceIn(0, CHANNEL_MAX)
        return Rgb(channel(r1), channel(g1), channel(b1))
    }

    private companion object {
        const val SECTOR_DEGREES = 60.0
        const val CHANNEL_MAX = 255
    }
}
