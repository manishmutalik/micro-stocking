// Unit and property tests for batch allocation and scan checks. Rules: INV-03, INV-04, INV-06, INV-07, STK-03.

package com.microstock.inventory

import com.microstock.inventory.domain.Allocation
import com.microstock.inventory.domain.BatchStock
import com.microstock.inventory.domain.PickRules
import com.microstock.inventory.domain.ReservedLine
import com.microstock.inventory.domain.ScanProblem
import net.jqwik.api.ForAll
import net.jqwik.api.Property
import net.jqwik.api.constraints.IntRange
import net.jqwik.api.constraints.Size
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class AllocationTest {
    private val today = LocalDate.of(2026, 12, 19)

    private fun batch(
        number: String,
        daysLeft: Long,
        onHand: Int,
        reserved: Int = 0,
    ) = BatchStock(UUID.randomUUID(), number, today.plusDays(daysLeft), onHand, reserved)

    @Test
    fun `takes the batch with the earliest expiry first (INV-03)`() {
        val late = batch("LATE", 400, 10)
        val early = batch("EARLY", 200, 3)
        val takes = Allocation.firstExpiryFirstOut(listOf(late, early), 5, today, 45)!!
        assertThat(takes.map { it.batchId to it.quantity }).containsExactly(early.batchId to 3, late.batchId to 2)
    }

    @Test
    fun `skips batches with under the minimum days left (INV-07)`() {
        val shortDated = batch("OLD", 20, 50)
        val good = batch("NEW", 300, 4)
        assertThat(Allocation.firstExpiryFirstOut(listOf(shortDated, good), 4, today, 45)!!.single().batchId).isEqualTo(good.batchId)
        assertThat(Allocation.firstExpiryFirstOut(listOf(shortDated, good), 5, today, 45)).isNull()
        assertThat(Allocation.sellableUnits(listOf(shortDated, good), today, 45)).isEqualTo(4)
    }

    @Test
    fun `available is on hand minus reserved and never negative (INV-06)`() {
        assertThat(batch("A", 300, 10, 4).available).isEqualTo(6)
        assertThat(batch("A", 300, 2, 5).available).isEqualTo(0)
    }

    @Property
    fun `never takes more than is available and either fills the order or takes nothing (INV-04)`(
        @ForAll @Size(max = 6) seeds: List<Int>,
        @ForAll @IntRange(min = 1, max = 120) quantity: Int,
    ) {
        val onHands = seeds.map { Math.floorMod(it, 31) } // 0..30 units per batch
        val batches = onHands.mapIndexed { i, units -> batch("B$i", 100L + i * 7, units, units / 3) }
        val takes = Allocation.firstExpiryFirstOut(batches, quantity, today, 45)
        val available = batches.sumOf { it.available }
        if (quantity > available) {
            assertThat(takes).isNull()
        } else {
            assertThat(takes!!.sumOf { it.quantity }).isEqualTo(quantity)
            takes.forEach { t -> assertThat(t.quantity).isLessThanOrEqualTo(batches.first { it.batchId == t.batchId }.available) }
        }
    }

    @Test
    fun `the pack screen blocks another product, a later batch and a short-dated unit (STK-03, INV-03, INV-07)`() {
        val sku = UUID.randomUUID()
        val reserved = listOf(ReservedLine(sku, "B-EARLY", today.plusDays(200)))
        assertThat(PickRules.check(reserved, UUID.randomUUID(), "B-EARLY", null, today, 45).problem).isEqualTo(ScanProblem.NOT_IN_ORDER)
        val wrong = PickRules.check(reserved, sku, "B-LATE", today.plusDays(400), today, 45)
        assertThat(wrong.problem).isEqualTo(ScanProblem.WRONG_BATCH)
        assertThat(wrong.reason).contains("B-EARLY")
        assertThat(PickRules.check(reserved, sku, "B-OLD", today.plusDays(10), today, 45).problem).isEqualTo(ScanProblem.SHORT_DATED)
        assertThat(PickRules.check(reserved, sku, "B-EARLY", null, today, 45).problem).isNull()
    }
}
