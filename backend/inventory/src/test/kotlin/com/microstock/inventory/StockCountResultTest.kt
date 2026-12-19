// Unit tests for scoring a stock count. Rule: INV-08.

package com.microstock.inventory

import com.microstock.inventory.domain.CountedLine
import com.microstock.inventory.domain.StockCountResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class StockCountResultTest {
    @Test
    fun `a count difference becomes an adjustment and lowers the accuracy score (INV-08)`() {
        val result = StockCountResult.of(listOf(CountedLine(40, 40), CountedLine(50, 48), CountedLine(10, 11)))
        assertThat(result.linesTotal).isEqualTo(3)
        assertThat(result.linesMatching).isEqualTo(1)
        assertThat(result.unitsOff).isEqualTo(3)
        assertThat(result.accuracyBps).isEqualTo(9700) // 1 - 3/100
        assertThat(CountedLine(50, 48).difference).isEqualTo(-2)
    }

    @Test
    fun `a perfect or empty count scores 100 percent (INV-08)`() {
        assertThat(StockCountResult.of(listOf(CountedLine(5, 5))).accuracyBps).isEqualTo(10_000)
        assertThat(StockCountResult.of(emptyList()).accuracyBps).isEqualTo(10_000)
        assertThat(StockCountResult.of(listOf(CountedLine(0, 3))).accuracyBps).isEqualTo(0)
    }
}
