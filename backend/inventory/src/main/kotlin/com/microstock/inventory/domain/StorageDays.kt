// Storage by day count, as a pure function. Module: inventory (module 3). Used for PAY-02 (brand storage
// fee) and PAY-05 (stockist storage pay).

package com.microstock.inventory.domain

/** Day index used for everything that happened to a batch before the period started. */
const val BEFORE_PERIOD = -1

/** Counts how long the units held at the end of a period were held within it. */
object StorageDays {
    /**
     * PAY-02: "per unit held at month end, by day count". Units of one batch are interchangeable, so a unit
     * on the shelf at the end has been there since the last day the batch dropped below that many units:
     * walking back from the last day, the units still counted never exceed any day-end stock on the way.
     *
     * @param changes on-hand change per day of the period (0 = first day), [BEFORE_PERIOD] for all earlier ones
     * @param days length of the period
     * @return units held at the end, and the days they were held summed over those units
     */
    fun held(
        changes: Map<Int, Int>,
        days: Int,
    ): Pair<Int, Long> {
        var onHand = changes[BEFORE_PERIOD] ?: 0
        val dayEnds = (0 until days).map { day -> (onHand + (changes[day] ?: 0)).also { onHand = it } }
        val atEnd = dayEnds.lastOrNull() ?: return 0 to 0L
        var counted = atEnd
        val unitDays = dayEnds.asReversed().sumOf { stock -> minOf(counted, stock).also { counted = it }.toLong() }
        return atEnd to unitDays
    }
}
