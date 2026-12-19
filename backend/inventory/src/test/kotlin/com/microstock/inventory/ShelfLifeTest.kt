// Unit tests for the shelf-life rules. Rules: INV-02, INV-07.

package com.microstock.inventory

import com.microstock.inventory.domain.ShelfLife
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ShelfLifeTest {
    private val today = LocalDate.of(2026, 12, 19)

    @Test
    fun `refuses inbound stock with under the minimum months of shelf life left (INV-02)`() {
        assertThat(ShelfLife.refusedAtInbound(LocalDate.of(2027, 12, 18), today, 12)).isTrue()
        assertThat(ShelfLife.refusedAtInbound(LocalDate.of(2027, 12, 19), today, 12)).isFalse()
        assertThat(ShelfLife.refusedAtInbound(LocalDate.of(2027, 10, 19), today, 10)).isFalse()
    }

    @Test
    fun `a unit with under the minimum days left is not sellable (INV-07)`() {
        assertThat(ShelfLife.sellable(today.plusDays(44), today, 45)).isFalse()
        assertThat(ShelfLife.sellable(today.plusDays(45), today, 45)).isTrue()
        assertThat(ShelfLife.sellable(today.minusDays(1), today, 45)).isFalse()
    }
}
