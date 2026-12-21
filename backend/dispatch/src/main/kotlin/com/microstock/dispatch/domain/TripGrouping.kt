// Grouping packed orders into trips. Module: dispatch (module 5). Rules: DSP-04, DSP-05, DSP-06.

package com.microstock.dispatch.domain

import java.util.UUID

/**
 * One packed order part waiting for a trip.
 *
 * @property dropKey identifies the delivery address: parts with the same key in the same slot become
 *   one drop (DSP-05), whatever their brand
 * @property dropAreaId the delivery area of the address
 */
data class PackedPart(
    val assignmentId: UUID,
    val orderId: UUID,
    val stockistId: UUID,
    val dropKey: String,
    val dropAreaId: UUID,
)

/** One stop of a trip: one address, one or more orders (DSP-05). */
data class PlannedDrop(
    val dropKey: String,
    val parts: List<PackedPart>,
)

/**
 * A trip: one pickup at one stockist, one carrier booking, one or more drops.
 *
 * @property carrierCode the carrier chosen for it (DSP-06), null when no carrier is enabled
 */
data class PlannedTrip(
    val stockistId: UUID,
    val dropAreaId: UUID,
    val carrierCode: String?,
    val drops: List<PlannedDrop>,
)

/** A carrier as trip planning sees it. */
data class CarrierChoice(
    val code: String,
    val supportsMultiDrop: Boolean,
    /** Quoted price in paise, or null when the carrier is booked by hand and gives no quote (DLV-05). */
    val quotePaise: Long?,
)

/** Pure trip-planning rules. */
object TripGrouping {
    /**
     * DSP-04 / DSP-05: groups packed parts into trips by stockist and drop area. Parts for the same
     * address become one drop. A group with several drops becomes one multi-drop trip only when the
     * chosen carrier supports it; otherwise each drop is its own trip.
     *
     * @param chooseCarrier picks the carrier for a trip with the given number of drops (DSP-06 applies
     *   inside); it is called once per trip, in planning order, so it can count the trips already chosen
     */
    fun group(
        parts: List<PackedPart>,
        chooseCarrier: (stockistId: UUID, drops: Int) -> CarrierChoice?,
    ): List<PlannedTrip> {
        val trips = mutableListOf<PlannedTrip>()
        parts
            .groupBy { it.stockistId to it.dropAreaId }
            .toSortedMap(compareBy<Pair<UUID, UUID>> { it.first }.thenBy { it.second })
            .forEach { (key, groupParts) ->
                val drops =
                    groupParts
                        .groupBy { it.dropKey }
                        .toSortedMap()
                        .map { (dropKey, p) -> PlannedDrop(dropKey, p.sortedBy { it.orderId }) }
                val multi = if (drops.size > 1) chooseCarrier(key.first, drops.size) else null
                if (multi != null && multi.supportsMultiDrop) {
                    trips += PlannedTrip(key.first, key.second, multi.code, drops)
                } else {
                    // DSP-04: no multi-drop carrier for this group, so one trip per address.
                    drops.forEach { drop -> trips += PlannedTrip(key.first, key.second, chooseCarrier(key.first, 1)?.code, listOf(drop)) }
                }
            }
        return trips
    }
}

/** DSP-06 carrier choice, as a pure function. */
object CarrierShare {
    private const val FULL_BPS = 10_000L

    /**
     * Picks the carrier for one more trip: the cheapest (DLV-01) whose share of the city's trips over
     * the last 7 days stays at or under [maxShareBps] (`carrier.maxSharePct`) once this trip is added.
     * Carriers without a quote (booked by hand, DLV-05) count as dearer than any quoted one.
     *
     * When every carrier would break the cap (at the very start, one trip is 100 % of the trips), the one
     * with the lowest share after this trip is chosen, so shares even out as trips accumulate.
     *
     * @param tripsLast7Days trips per carrier code in the city over the rolling 7 days
     * @param needsMultiDrop only carriers that support multi-drop trips are considered
     */
    fun choose(
        options: List<CarrierChoice>,
        tripsLast7Days: Map<String, Int>,
        maxShareBps: Int,
        needsMultiDrop: Boolean,
    ): CarrierChoice? {
        val eligible = options.filter { !needsMultiDrop || it.supportsMultiDrop }
        if (eligible.isEmpty()) return null
        val total = tripsLast7Days.values.sum() + 1

        fun shareAfterBps(code: String) = ((tripsLast7Days[code] ?: 0) + 1) * FULL_BPS / total
        val byPrice = eligible.sortedWith(compareBy<CarrierChoice, Long?>(nullsLast()) { it.quotePaise }.thenBy { it.code })
        // minBy keeps the first of equal shares, and byPrice is cheapest first.
        return byPrice.firstOrNull { shareAfterBps(it.code) <= maxShareBps } ?: byPrice.minBy { shareAfterBps(it.code) }
    }
}
