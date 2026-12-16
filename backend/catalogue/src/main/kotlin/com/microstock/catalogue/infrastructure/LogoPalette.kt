// Suggests brand colours from an uploaded logo. Module: catalogue (module 2). Rules: CAT-06
// ("entered as hex or suggested automatically from the uploaded logo").

package com.microstock.catalogue.infrastructure

import com.microstock.catalogue.domain.Rgb
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Finds the most common clearly coloured shades in a logo. Near-white, near-black, grey and
 * transparent pixels are ignored because they are backgrounds and outlines, not brand colours.
 */
@Component
class LogoPalette {
    /**
     * Up to two suggested colours (primary first), or an empty list if the image can't be read or
     * has no clear colour.
     */
    fun suggest(image: ByteArray): List<String> {
        val picture = runCatching { ImageIO.read(ByteArrayInputStream(image)) }.getOrNull() ?: return emptyList()
        val counts = HashMap<Int, Int>()
        val step = maxOf(1, maxOf(picture.width, picture.height) / SAMPLE_GRID)
        for (y in 0 until picture.height step step) {
            for (x in 0 until picture.width step step) {
                colourfulPixel(picture.getRGB(x, y))?.let { counts.merge(quantise(it), 1, Int::plus) }
            }
        }
        return counts.entries
            .sortedByDescending { it.value }
            .map { Rgb((it.key shr RED_SHIFT) and MASK, (it.key shr GREEN_SHIFT) and MASK, it.key and MASK).hex }
            .take(MAX_SUGGESTIONS)
    }

    // Skips see-through pixels and greys, whites and near-blacks, which say nothing about the brand colour.
    private fun colourfulPixel(argb: Int): Rgb? {
        if ((argb ushr ALPHA_SHIFT) < OPAQUE_ENOUGH) return null
        val colour = Rgb((argb shr RED_SHIFT) and MASK, (argb shr GREEN_SHIFT) and MASK, argb and MASK)
        val hsl = colour.toHsl()
        return colour.takeIf { hsl.s >= MIN_SATURATION && hsl.l in MIN_LIGHTNESS..MAX_LIGHTNESS }
    }

    // Groups similar shades into buckets of 32 per channel and keeps the bucket centre.
    private fun quantise(c: Rgb): Int {
        fun bucket(v: Int) = (v / BUCKET) * BUCKET + BUCKET / 2
        return (bucket(c.r) shl RED_SHIFT) or (bucket(c.g) shl GREEN_SHIFT) or bucket(c.b)
    }

    private companion object {
        const val SAMPLE_GRID = 100
        const val ALPHA_SHIFT = 24
        const val OPAQUE_ENOUGH = 200
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
        const val MASK = 0xFF
        const val MIN_SATURATION = 0.2
        const val MIN_LIGHTNESS = 0.12
        const val MAX_LIGHTNESS = 0.92
        const val BUCKET = 32
        const val MAX_SUGGESTIONS = 2
    }
}
