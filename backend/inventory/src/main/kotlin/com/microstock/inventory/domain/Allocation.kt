// Choosing batches for an order and checking scanned units. Module: inventory (module 3).
// Rules: INV-03 (first-expiry-first-out), INV-06 (available = on hand - reserved), INV-07 (short-dated
// units are never picked), STK-03 (the pack screen explains a refusal in one line).

package com.microstock.inventory.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** One batch's stock as the allocator sees it. */
data class BatchStock(
    val batchId: UUID,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val onHand: Int,
    val reserved: Int,
) {
    /** INV-06: what is left to sell from this batch. Never negative, even after a count adjustment. */
    val available: Int get() = (onHand - reserved).coerceAtLeast(0)
}

/** Units to take from one batch. */
data class BatchTake(
    val batchId: UUID,
    val quantity: Int,
)

/** Pure allocation rules. */
object Allocation {
    /**
     * Picks [quantity] units from [batches]: earliest expiry first (INV-03), ignoring batches with
     * under [minDaysAtDispatch] days left (INV-07).
     *
     * @return the takes in pick order, or null if the sellable stock is short (INV-04: then nothing is held)
     */
    fun firstExpiryFirstOut(
        batches: List<BatchStock>,
        quantity: Int,
        today: LocalDate,
        minDaysAtDispatch: Int,
    ): List<BatchTake>? {
        require(quantity > 0) { "Quantity must be positive" }
        var remaining = quantity
        val takes = mutableListOf<BatchTake>()
        for (batch in sellableInPickOrder(batches, today, minDaysAtDispatch)) {
            if (remaining == 0) break
            val take = minOf(batch.available, remaining)
            if (take > 0) {
                takes += BatchTake(batch.batchId, take)
                remaining -= take
            }
        }
        return if (remaining == 0) takes else null
    }

    /** INV-06 / INV-07: sellable units across [batches]. */
    fun sellableUnits(
        batches: List<BatchStock>,
        today: LocalDate,
        minDaysAtDispatch: Int,
    ): Int = sellableInPickOrder(batches, today, minDaysAtDispatch).sumOf { it.available }

    private fun sellableInPickOrder(
        batches: List<BatchStock>,
        today: LocalDate,
        minDaysAtDispatch: Int,
    ) = batches
        .filter { ShelfLife.sellable(it.expiryDate, today, minDaysAtDispatch) }
        .sortedWith(compareBy<BatchStock> { it.expiryDate }.thenBy { it.batchNumber })
}

/** A batch reserved for an order, for checking scans. */
data class ReservedLine(
    val skuId: UUID,
    val batchNumber: String,
    val expiryDate: LocalDate,
)

/** The outcome of checking one scanned unit. */
data class ScanVerdict(
    val problem: ScanProblem?,
    val reason: String?,
)

/** Why a scanned unit is refused. */
enum class ScanProblem { NOT_IN_ORDER, WRONG_BATCH, SHORT_DATED }

/** Pure checks for the pack screen (STK-03). */
object PickRules {
    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /**
     * Checks a scanned unit.
     *
     * @param scannedExpiry the scanned batch's expiry if it is known at this stockist, else null
     */
    @Suppress("ReturnCount")
    fun check(
        reserved: List<ReservedLine>,
        skuId: UUID,
        batchNumber: String,
        scannedExpiry: LocalDate?,
        today: LocalDate,
        minDaysAtDispatch: Int,
    ): ScanVerdict {
        val forSku = reserved.filter { it.skuId == skuId }.sortedBy { it.expiryDate }
        if (forSku.isEmpty()) return ScanVerdict(ScanProblem.NOT_IN_ORDER, "This product is not in this order.")
        val expiry = forSku.firstOrNull { it.batchNumber == batchNumber }?.expiryDate ?: scannedExpiry
        // INV-07: refuse a short-dated unit whichever batch it is.
        if (expiry != null && !ShelfLife.sellable(expiry, today, minDaysAtDispatch)) {
            return ScanVerdict(ScanProblem.SHORT_DATED, "Expires ${DATE.format(expiry)}: too soon to send. Keep it aside for the brand.")
        }
        // INV-03: only the batches chosen first-expiry-first-out may go in.
        if (forSku.none { it.batchNumber == batchNumber }) {
            return ScanVerdict(ScanProblem.WRONG_BATCH, "Use batch ${forSku.first().batchNumber} first: it expires sooner.")
        }
        return ScanVerdict(null, null)
    }
}
