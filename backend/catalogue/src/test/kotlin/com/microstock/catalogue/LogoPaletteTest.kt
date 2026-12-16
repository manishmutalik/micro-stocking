// Unit tests for colours suggested from a logo. Module: catalogue (module 2). Rules: CAT-06.

package com.microstock.catalogue

import com.microstock.catalogue.domain.Rgb
import com.microstock.catalogue.infrastructure.LogoPalette
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class LogoPaletteTest {
    private fun logo(): ByteArray {
        val image = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, 100, 100) // background: ignored
        g.color = Color(0x2F, 0x6B, 0x4F)
        g.fillRect(0, 0, 100, 60) // the main brand colour
        g.color = Color(0xE0, 0x8A, 0x2C)
        g.fillRect(0, 60, 100, 20) // a second colour
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `suggests the logo's main colours, most common first, ignoring white (CAT-06)`() {
        val suggestions = LogoPalette().suggest(logo())
        assertThat(suggestions).hasSize(2)
        val primary = Rgb.parse(suggestions[0])
        assertThat(primary.g).isGreaterThan(primary.r) // green family first
        val accent = Rgb.parse(suggestions[1])
        assertThat(accent.r).isGreaterThan(accent.b) // then the orange
    }

    @Test
    fun `an unreadable file gives no suggestions`() {
        assertThat(LogoPalette().suggest(byteArrayOf(1, 2, 3))).isEmpty()
    }
}
