// Splitting an order across the fewest stockists. Module: dispatch (module 5). Rules: DSP-01, DSP-02.

package com.microstock.dispatch.domain

import java.util.UUID

/** One part of a planned order: a stockist and the SKUs (with quantities) they pack. */
data class PlannedPart(
    val stockistId: UUID,
    val lines: Map<UUID, Int>,
)

/** DSP-02 planning, as pure functions. */
object SplitPlanner {
    /** Above this many parts an order is not worth splitting; ops handle it (AssignmentFailed). */
    const val MAX_PARTS = 3

    /**
     * Plans which stockists pack an order.
     *
     * DSP-01: when one stockist holds every line, the best-ranked of them packs it all.
     * DSP-02: otherwise the order is split across the fewest stockists; among plans with the same
     * number of parts, the one whose stockists rank best wins. Each SKU line goes whole to one stockist.
     *
     * @param wanted quantity per SKU
     * @param ranked candidates best first (from [StockistScoring.rank])
     * @param stock sellable units per SKU at each candidate
     * @return the parts, or null when no combination of up to [MAX_PARTS] stockists can fill the order
     */
    fun plan(
        wanted: Map<UUID, Int>,
        ranked: List<UUID>,
        stock: Map<UUID, Map<UUID, Int>>,
    ): List<PlannedPart>? {
        if (wanted.isEmpty()) return emptyList()
        // Only stockists who can fill at least one line are worth considering.
        val useful = ranked.filter { s -> wanted.any { (sku, qty) -> holds(stock, s, sku, qty) } }
        for (size in 1..minOf(MAX_PARTS, useful.size)) {
            combinations(useful.indices.toList(), size)
                .map { idx -> idx.map { useful[it] } }
                .firstNotNullOfOrNull { group -> assign(wanted, group, stock) }
                ?.let { return it }
        }
        return null
    }

    // Each line goes to the best-ranked stockist of the group who holds it; null if a line can't be placed.
    private fun assign(
        wanted: Map<UUID, Int>,
        group: List<UUID>,
        stock: Map<UUID, Map<UUID, Int>>,
    ): List<PlannedPart>? {
        val byStockist = linkedMapOf<UUID, MutableMap<UUID, Int>>()
        for ((sku, qty) in wanted) {
            val stockist = group.firstOrNull { holds(stock, it, sku, qty) } ?: return null
            byStockist.getOrPut(stockist) { linkedMapOf() }[sku] = qty
        }
        // A group member who ends up with no lines means a smaller group already works.
        if (byStockist.size < group.size) return null
        return byStockist.map { (s, lines) -> PlannedPart(s, lines) }
    }

    private fun holds(
        stock: Map<UUID, Map<UUID, Int>>,
        stockist: UUID,
        sku: UUID,
        quantity: Int,
    ) = (stock[stockist]?.get(sku) ?: 0) >= quantity

    // Index combinations in lexicographic order, so better-ranked stockists come first.
    private fun combinations(
        items: List<Int>,
        size: Int,
    ): Sequence<List<Int>> =
        sequence {
            if (size == 0) {
                yield(emptyList())
                return@sequence
            }
            for (i in items.indices) {
                val head = items[i]
                combinations(items.drop(i + 1), size - 1).forEach { yield(listOf(head) + it) }
            }
        }
}
