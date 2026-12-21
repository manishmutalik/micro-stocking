// Choosing the stockist who packs an order. Module: dispatch (module 5). Rule: DSP-01.

package com.microstock.dispatch.domain

import java.util.UUID

/**
 * A stockist who could pack an order: in the customer's area, holding every line, available for the
 * slot and with capacity left (DSP-01's filters are applied before scoring).
 *
 * @property distanceMeters straight-line distance from the stockist's home to the delivery address
 * @property monthlyOrders orders assigned to this stockist in the area this month (fair rotation)
 * @property onTimeBps share of their past orders packed before the deadline, in basis points; null
 *   for a new stockist with no deadline passed yet
 * @property accuracyBps unit accuracy of their latest stock count (INV-08), in basis points; null
 *   before their first count
 */
data class Candidate(
    val stockistId: UUID,
    val distanceMeters: Double,
    val monthlyOrders: Int,
    val onTimeBps: Int?,
    val accuracyBps: Int?,
)

/**
 * How much each DSP-01 factor counts, from the settings `dispatch.weightDistancePct`,
 * `dispatch.weightFairSharePct` and `dispatch.weightReliabilityPct` (basis points).
 */
data class ScoreWeights(
    val distanceBps: Int,
    val fairShareBps: Int,
    val reliabilityBps: Int,
) {
    init {
        require(distanceBps >= 0 && fairShareBps >= 0 && reliabilityBps >= 0) { "Weights can't be negative" }
        require(distanceBps + fairShareBps + reliabilityBps > 0) { "At least one weight must be above zero" }
    }
}

/**
 * DSP-01: the score breakdown stored on every assignment. Each factor is between 0 and 1 (1 = best);
 * [total] is their weighted average.
 *
 * @property distance 1 for a stockist at the address, falling to 0 for the farthest candidate
 * @property fairShare 1 for the candidate with the fewest orders this month, 0 for the most
 * @property reliability on-time packing times count accuracy (1 when there is no history yet)
 */
data class ScoreBreakdown(
    val distance: Double,
    val fairShare: Double,
    val reliability: Double,
    val total: Double,
    val distanceMeters: Double,
    val monthlyOrders: Int,
    val onTimeBps: Int?,
    val accuracyBps: Int?,
)

/** A candidate with its score. */
data class ScoredCandidate(
    val candidate: Candidate,
    val score: ScoreBreakdown,
)

/** DSP-01 scoring, as pure functions. */
object StockistScoring {
    private const val FULL_BPS = 10_000.0

    /**
     * Ranks [candidates] best first on distance, fair rotation and reliability, weighted by [weights].
     * Ties go to the nearer stockist, then to the lower ID so the order is always the same.
     */
    fun rank(
        candidates: List<Candidate>,
        weights: ScoreWeights,
    ): List<ScoredCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val farthest = candidates.maxOf { it.distanceMeters }
        val fewest = candidates.minOf { it.monthlyOrders }
        val most = candidates.maxOf { it.monthlyOrders }
        val weightSum = (weights.distanceBps + weights.fairShareBps + weights.reliabilityBps).toDouble()
        return candidates
            .map { c ->
                // Distance relative to the farthest candidate: the nearest scores highest.
                val distance = if (farthest <= 0.0) 1.0 else 1.0 - c.distanceMeters / farthest
                // Fair rotation: whoever has had the fewest orders in the area this month scores 1.
                val fair = if (most == fewest) 1.0 else (most - c.monthlyOrders).toDouble() / (most - fewest)
                // A new stockist starts with a clean record rather than being starved of orders.
                val reliability = (c.onTimeBps ?: FULL_BPS.toInt()) / FULL_BPS * ((c.accuracyBps ?: FULL_BPS.toInt()) / FULL_BPS)
                val total =
                    (weights.distanceBps * distance + weights.fairShareBps * fair + weights.reliabilityBps * reliability) / weightSum
                ScoredCandidate(
                    c,
                    ScoreBreakdown(distance, fair, reliability, total, c.distanceMeters, c.monthlyOrders, c.onTimeBps, c.accuracyBps),
                )
            }.sortedWith(
                compareByDescending<ScoredCandidate> { it.score.total }
                    .thenBy { it.candidate.distanceMeters }
                    .thenBy { it.candidate.stockistId },
            )
    }
}
