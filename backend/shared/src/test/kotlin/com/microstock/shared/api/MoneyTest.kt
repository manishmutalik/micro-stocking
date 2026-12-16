// Tests for Money. Module: shared. Rules: PAY-01.

package com.microstock.shared.api

import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import net.jqwik.api.ForAll
import net.jqwik.api.Property
import net.jqwik.api.constraints.IntRange
import net.jqwik.api.constraints.LongRange
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue

/** Test payload. */
private data class Line(
    val price: Money,
)

class MoneyTest {
    @Test
    fun `stores rupees as integer paise (PAY-01)`() {
        assertThat(Money.ofRupees(59).paise).isEqualTo(5900L)
    }

    @Test
    fun `rounds a half paisa away from zero when applying a percentage (PAY-01)`() {
        // 9% of ₹0.50 = 4.5 paise -> 5 paise
        assertThat(Money(50).percentOf(BasisPoints.ofPercent(9))).isEqualTo(Money(5))
        // 9% of ₹1,799 = ₹161.91
        assertThat(Money.ofRupees(1799).percentOf(BasisPoints.ofPercent(9))).isEqualTo(Money(16191))
    }

    @Test
    fun `formats amounts in the Indian numbering system`() {
        assertThat(Money.ofRupees(125000).toDisplayString()).isEqualTo("₹1,25,000")
        assertThat(Money.ofRupees(7500).toDisplayString()).isEqualTo("₹7,500")
        assertThat(Money(5950).toDisplayString()).isEqualTo("₹59.50")
        assertThat(Money.ofRupees(12345678).toDisplayString()).isEqualTo("₹1,23,45,678")
        assertThat(Money(-1500).toDisplayString()).isEqualTo("-₹15")
    }

    @Test
    fun `refuses to overflow instead of wrapping around (PAY-01)`() {
        assertThatThrownBy { Money(Long.MAX_VALUE) + Money(1) }.isInstanceOf(ArithmeticException::class.java)
    }

    @Test
    fun `sums an empty list to zero`() {
        assertThat(emptyList<Money>().sum()).isEqualTo(Money.ZERO)
    }

    @Test
    fun `is written to JSON as a plain paise number`() {
        val mapper = jacksonObjectMapper()
        val json = mapper.writeValueAsString(Line(Money(17900)))
        assertThat(json).isEqualTo("""{"price":17900}""")
        assertThat(mapper.readValue<Line>(json).price).isEqualTo(Money(17900))
    }

    @Property
    fun `adding then subtracting an amount gives the original amount (PAY-01)`(
        @ForAll @LongRange(min = -1_000_000_000_000, max = 1_000_000_000_000) a: Long,
        @ForAll @LongRange(min = -1_000_000_000_000, max = 1_000_000_000_000) b: Long,
    ) {
        assertThat(Money(a) + Money(b) - Money(b)).isEqualTo(Money(a))
    }

    @Property
    fun `a percentage share never exceeds the whole amount (PAY-01)`(
        @ForAll @LongRange(min = 0, max = 100_000_000_000) paise: Long,
        @ForAll @IntRange(min = 0, max = 10_000) bps: Int,
    ) {
        val share = Money(paise).percentOf(BasisPoints(bps))
        assertThat(share.paise).isBetween(0L, paise)
    }
}
