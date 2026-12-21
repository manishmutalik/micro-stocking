package com.microstock.dispatch.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

class DispatchRulesTest {
    private val weights = ScoreWeights(distanceBps = 3000, fairShareBps = 5000, reliabilityBps = 2000)
    private val a = UUID.fromString("00000000-0000-0000-0000-00000000000a")
    private val b = UUID.fromString("00000000-0000-0000-0000-00000000000b")
    private val c = UUID.fromString("00000000-0000-0000-0000-00000000000c")
    private val skuX = UUID.fromString("00000000-0000-0000-0000-0000000000f1")
    private val skuY = UUID.fromString("00000000-0000-0000-0000-0000000000f2")

    @Test
    fun `DSP-01 the nearer stockist wins when everything else is equal`() {
        val ranked = StockistScoring.rank(listOf(Candidate(b, 2_000.0, 5, null, null), Candidate(a, 500.0, 5, null, null)), weights)
        assertThat(ranked.map { it.candidate.stockistId }).containsExactly(a, b)
        assertThat(ranked.first().score.distance).isEqualTo(0.75)
        // No history yet: a new stockist counts as fully reliable rather than being starved.
        assertThat(ranked.first().score.reliability).isEqualTo(1.0)
    }

    @Test
    fun `DSP-01 fair rotation can outweigh distance and a poor record lowers the score`() {
        val busyNear = Candidate(a, 400.0, 40, 9_000, 9_000)
        val quietFar = Candidate(b, 1_600.0, 10, 9_000, 9_000)
        assertThat(
            StockistScoring
                .rank(listOf(busyNear, quietFar), weights)
                .first()
                .candidate.stockistId,
        ).isEqualTo(b)

        val unreliable = Candidate(c, 1_000.0, 10, 5_000, 6_000)
        val scored = StockistScoring.rank(listOf(quietFar, unreliable), weights).associateBy { it.candidate.stockistId }
        assertThat(scored.getValue(c).score.reliability).isEqualTo(0.3)
    }

    @Test
    fun `DSP-01 over 300 orders three stockists each get a share within 10 percent of a third`() {
        val distances = mapOf(a to 500.0, b to 1_000.0, c to 1_500.0)
        val orders = mutableMapOf(a to 0, b to 0, c to 0)
        repeat(300) {
            val candidates = distances.map { (id, d) -> Candidate(id, d, orders.getValue(id), null, null) }
            val winner =
                StockistScoring
                    .rank(candidates, weights)
                    .first()
                    .candidate.stockistId
            orders[winner] = orders.getValue(winner) + 1
        }
        orders.values.forEach { assertThat(it).isBetween(90, 110) }
    }

    @Test
    fun `DSP-01 ties are broken by distance then by ID so the ranking never flips`() {
        val ranked = StockistScoring.rank(listOf(Candidate(b, 0.0, 0, null, null), Candidate(a, 0.0, 0, null, null)), weights)
        assertThat(ranked.map { it.candidate.stockistId }).containsExactly(a, b)
    }

    @Test
    fun `DSP-02 one stockist holding everything packs it all`() {
        val stock = mapOf(a to mapOf(skuX to 5, skuY to 5), b to mapOf(skuX to 5, skuY to 5))
        val plan = SplitPlanner.plan(mapOf(skuX to 2, skuY to 1), listOf(b, a), stock)!!
        assertThat(plan).containsExactly(PlannedPart(b, mapOf(skuX to 2, skuY to 1)))
    }

    @Test
    fun `DSP-02 an order splits across the fewest stockists and each line goes whole to one`() {
        val stock = mapOf(a to mapOf(skuX to 1), b to mapOf(skuX to 3), c to mapOf(skuY to 2))
        val plan = SplitPlanner.plan(mapOf(skuX to 2, skuY to 2), listOf(a, b, c), stock)!!
        assertThat(plan).containsExactlyInAnyOrder(PlannedPart(b, mapOf(skuX to 2)), PlannedPart(c, mapOf(skuY to 2)))
    }

    @Test
    fun `DSP-02 no plan when nobody holds a line`() {
        assertThat(SplitPlanner.plan(mapOf(skuX to 9), listOf(a, b), mapOf(a to mapOf(skuX to 1)))).isNull()
    }

    @Test
    fun `DSP-04 parts for the same address become one drop and a multi-drop carrier takes the whole area`() {
        val area = UUID.randomUUID()
        val parts =
            listOf(
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), a, "home-1", area),
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), a, "home-1", area),
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), a, "home-2", area),
            )
        val trips = TripGrouping.group(parts) { _, _ -> CarrierChoice("porter", true, 9_000) }
        assertThat(trips).hasSize(1)
        assertThat(trips.single().drops.map { it.dropKey }).containsExactly("home-1", "home-2")
        assertThat(
            trips
                .single()
                .drops
                .first()
                .parts,
        ).hasSize(2)
    }

    @Test
    fun `DSP-05 without a multi-drop carrier each address gets its own trip`() {
        val area = UUID.randomUUID()
        val parts =
            listOf(
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), a, "home-1", area),
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), a, "home-2", area),
                PackedPart(UUID.randomUUID(), UUID.randomUUID(), b, "home-1", area),
            )
        val trips = TripGrouping.group(parts) { _, _ -> CarrierChoice("shadowfax", false, 6_000) }
        assertThat(trips).hasSize(3)
        assertThat(trips.map { it.carrierCode }.toSet()).containsExactly("shadowfax")
    }

    @Test
    fun `DSP-06 the cheapest carrier is chosen until it would pass the share cap`() {
        val options =
            listOf(CarrierChoice("porter", true, 8_000), CarrierChoice("borzo", true, 9_000), CarrierChoice("manual", false, null))
        assertThat(CarrierShare.choose(options, mapOf("porter" to 3, "borzo" to 3), 6_000, false)!!.code).isEqualTo("porter")
        // Porter already has 6 of 10: one more would make 7 of 11 (63.6 %) > 60 %.
        assertThat(CarrierShare.choose(options, mapOf("porter" to 6, "borzo" to 4), 6_000, false)!!.code).isEqualTo("borzo")
        assertThat(CarrierShare.choose(options, emptyMap(), 6_000, true)!!.code).isEqualTo("porter")
        assertThat(CarrierShare.choose(listOf(CarrierChoice("manual", false, null)), emptyMap(), 6_000, true)).isNull()
    }

    @Test
    fun `DSP-07 an area opens only with enough committed brands and an approved stockist`() {
        val blocked = AreaOpening.check(listOf(150, 80, 200), minBrands = 3, minOrdersPerBrandMonth = 100, approvedStockists = 0)
        assertThat(blocked.canOpen).isFalse()
        assertThat(blocked.qualifyingBrands).isEqualTo(2)
        assertThat(blocked.reasons).hasSize(2)
        assertThat(AreaOpening.check(listOf(150, 100, 200), 3, 100, 1).canOpen).isTrue()
    }

    @Test
    fun `DSP-01 stockists on leave, off-day or at capacity are not available`() {
        val weekdays =
            Availability(
                DayOfWeek.entries.take(5).toSet(),
                LocalTime.of(9, 0),
                LocalTime.of(18, 0),
                2,
                LocalDate.of(2026, 12, 24),
                LocalDate.of(2026, 12, 26),
            )
        assertThat(weekdays.availableOn(LocalDate.of(2026, 12, 21))).isTrue() // Monday
        assertThat(weekdays.availableOn(LocalDate.of(2026, 12, 20))).isFalse() // Sunday
        assertThat(weekdays.availableOn(LocalDate.of(2026, 12, 24))).isFalse() // on leave
        assertThat(weekdays.hasCapacity(1)).isTrue()
        assertThat(weekdays.hasCapacity(2)).isFalse()
        assertThat(Availability.default(10).availableOn(LocalDate.of(2026, 12, 20))).isTrue()
    }
}
