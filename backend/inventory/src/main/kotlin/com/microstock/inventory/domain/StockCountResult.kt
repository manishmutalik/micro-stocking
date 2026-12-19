// Comparing a stock count with the ledger. Module: inventory (module 3). Rule: INV-08.

package com.microstock.inventory.domain

/** One counted batch: what the ledger says and what the stockist found. */
data class CountedLine(
    val expected: Int,
    val counted: Int,
) {
    /** INV-08: the adjustment needed (positive = more found than the ledger says). */
    val difference: Int get() = counted - expected
}

/**
 * The outcome of a count.
 *
 * @property accuracyBps unit accuracy in basis points (10 000 = 100 %): 1 - (sum of |differences| /
 *   units expected), floored at 0. Compared with `quality.minStockAccuracyPct` by reporting and payments.
 */
data class StockCountResult(
    val linesTotal: Int,
    val linesMatching: Int,
    val unitsExpected: Int,
    val unitsCounted: Int,
    val unitsOff: Int,
    val accuracyBps: Int,
) {
    companion object {
        private const val FULL_BPS = 10_000L

        /** INV-08: scores [lines]. An empty count, or one where nothing was expected or found, is 100 %. */
        fun of(lines: List<CountedLine>): StockCountResult {
            val expected = lines.sumOf { it.expected }
            val off = lines.sumOf { kotlin.math.abs(it.difference) }
            val accuracy =
                when {
                    off == 0 -> FULL_BPS
                    expected == 0 -> 0L
                    else -> ((expected - off).coerceAtLeast(0) * FULL_BPS) / expected
                }
            return StockCountResult(
                linesTotal = lines.size,
                linesMatching = lines.count { it.difference == 0 },
                unitsExpected = expected,
                unitsCounted = lines.sumOf { it.counted },
                unitsOff = off,
                accuracyBps = accuracy.toInt(),
            )
        }
    }
}
