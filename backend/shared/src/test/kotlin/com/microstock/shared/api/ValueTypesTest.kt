// Tests for BasisPoints, TimeWindow and typed IDs. Module: shared.

package com.microstock.shared.api

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.UuidV7
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.time.TimeWindow
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

/** Test payload. */
private data class Ref(
    val brandId: BrandId,
    val orderId: OrderId?,
)

class ValueTypesTest {
    @Test
    fun `basis points print as a percentage`() {
        assertThat(BasisPoints.ofPercent(9).toString()).isEqualTo("9%")
        assertThat(BasisPoints(250).toString()).isEqualTo("2.5%")
        assertThat(BasisPoints(1).toString()).isEqualTo("0.01%")
    }

    @Test
    fun `basis points refuse values outside 0 to 100 percent`() {
        assertThatThrownBy { BasisPoints(10_001) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { BasisPoints(-1) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `parses the same-day window and checks membership`() {
        val window = TimeWindow.parse("18:00-21:00")
        assertThat(LocalTime.of(18, 0) in window).isTrue()
        assertThat(LocalTime.of(20, 59) in window).isTrue()
        assertThat(LocalTime.of(21, 0) in window).isFalse()
        assertThat(window.toString()).isEqualTo("18:00-21:00")
    }

    @Test
    fun `refuses a window that ends before it starts`() {
        assertThatThrownBy { TimeWindow.parse("21:00-18:00") }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `new IDs are UUID version 7 and sort by creation time`() {
        val earlier = UuidV7.next(Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC))
        val later = UuidV7.next(Clock.fixed(Instant.parse("2026-12-16T00:00:01Z"), ZoneOffset.UTC))
        assertThat(earlier.version()).isEqualTo(7)
        assertThat(earlier.variant()).isEqualTo(2)
        assertThat(earlier.toString() < later.toString()).isTrue()
    }

    @Test
    fun `typed IDs serialise as plain UUID strings and read back`() {
        val mapper = jacksonObjectMapper()
        val ref = Ref(BrandId.new(), OrderId.new())
        val json = mapper.writeValueAsString(ref)
        assertThat(json).isEqualTo("""{"brandId":"${ref.brandId}","orderId":"${ref.orderId}"}""")
        assertThat(mapper.readValue<Ref>(json)).isEqualTo(ref)
    }
}
