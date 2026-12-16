// Placeholder document images for local seed data (fictional people and brands have no real papers).
// Module: shared (module 0).

package com.microstock.shared.api.seed

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Draws a small PNG that says what document it stands in for. Seed data only. */
object SampleDocument {
    private const val WIDTH = 640
    private const val HEIGHT = 400
    private const val MARGIN = 40
    private const val TITLE_SIZE = 28
    private const val TEXT_SIZE = 18
    private const val LINE = 36

    /** A PNG showing [title] and [owner], marked as a sample. */
    fun png(
        title: String,
        owner: String,
    ): ByteArray {
        val image = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0xFA, 0xF7, 0xF2)
        g.fillRect(0, 0, WIDTH, HEIGHT)
        g.color = Color(0x2B, 0x2A, 0x33)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, TITLE_SIZE)
        g.drawString(title, MARGIN, MARGIN + LINE)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, TEXT_SIZE)
        g.drawString(owner, MARGIN, MARGIN + 2 * LINE)
        g.drawString("Sample document for local development. Not a real record.", MARGIN, HEIGHT - MARGIN)
        g.dispose()
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(image, "png", out)
            out.toByteArray()
        }
    }
}
