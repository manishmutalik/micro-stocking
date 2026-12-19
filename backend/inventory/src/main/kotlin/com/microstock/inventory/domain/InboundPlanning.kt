// Planning stock to send: the suggested split across stockists and carton labels.
// Module: inventory (module 3). Feature: brand portal `stock` ("system suggests a split").

package com.microstock.inventory.domain

import java.security.SecureRandom

/** Pure helpers for inbound notes. */
object InboundPlanning {
    /**
     * Suggests how to split [units] of one SKU over [stockists]: whole cartons of [unitsPerCarton],
     * as even as possible, giving any extra carton to the stockists holding the least of this SKU now.
     * A part carton, if any, goes to the stockist with the least stock.
     *
     * @param stockists each stockist's ID and their current units of this SKU
     * @return units per stockist ID, leaving out stockists that get none
     */
    fun <K> suggestSplit(
        units: Int,
        unitsPerCarton: Int,
        stockists: List<Pair<K, Int>>,
    ): Map<K, Int> {
        require(units > 0 && unitsPerCarton > 0) { "Units and carton size must be positive" }
        if (stockists.isEmpty()) return emptyMap()
        val byNeed = stockists.sortedBy { it.second }.map { it.first }
        val fullCartons = units / unitsPerCarton
        val split = byNeed.associateWith { 0 }.toMutableMap()
        repeat(fullCartons) { i -> split.merge(byNeed[i % byNeed.size], unitsPerCarton, Int::plus) }
        val rest = units % unitsPerCarton
        if (rest > 0) split.merge(byNeed[fullCartons % byNeed.size], rest, Int::plus)
        return split.filterValues { it > 0 }
    }

    /** Splits [units] into cartons of at most [unitsPerCarton]; the last may be smaller. */
    fun cartons(
        units: Int,
        unitsPerCarton: Int,
    ): List<Int> {
        require(units > 0 && unitsPerCarton > 0) { "Units and carton size must be positive" }
        return List(units / unitsPerCarton) { unitsPerCarton } + listOfNotNull((units % unitsPerCarton).takeIf { it > 0 })
    }

    private const val LABEL_LENGTH = 8
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ" // no 0/O, 1/I/L, U: easy to read aloud
    private val random = SecureRandom()

    /** A new carton label code such as `MS-7KQ2XH9P`, printed as a QR code and as text. */
    fun newLabelCode(): String = "MS-" + (1..LABEL_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
}
