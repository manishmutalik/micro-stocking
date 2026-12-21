// Finding and ranking the stockists who could pack (part of) an order. Module: dispatch (module 5).
// Rules: DSP-01 (area, stock, availability, capacity; score on distance, fair rotation, reliability),
// IDN-02 (only approved, unsuspended stockists).

package com.microstock.dispatch.application

import com.microstock.dispatch.domain.Candidate
import com.microstock.dispatch.domain.ScoredCandidate
import com.microstock.dispatch.domain.StockistScoring
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.SlotRow
import com.microstock.identity.api.StockistSummary
import com.microstock.inventory.api.InventoryApi
import com.microstock.shared.api.geo.GeoDistance
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Component
import java.time.LocalDate

/**
 * A ranked candidate with the sellable stock they hold of each wanted SKU.
 *
 * @property stock sellable units per wanted SKU (INV-06, INV-07)
 */
data class RankedStockist(
    val stockist: StockistSummary,
    val scored: ScoredCandidate,
    val stock: Map<SkuId, Int>,
)

/** DSP-01's filters and scoring over live data. */
@Component
class CandidateFinder(
    private val context: DispatchContext,
    private val assignments: JdbcAssignments,
    private val inventory: InventoryApi,
) {
    /**
     * DSP-01: stockists in [areaId] who are assignable (IDN-02), available on the slot's date and have
     * capacity left in it, ranked best first. [exclude] are skipped (DSP-03: the stockist who couldn't
     * fulfil, or ones already packing another part of the order).
     */
    fun rank(
        cityId: CityId,
        areaId: AreaId,
        slot: SlotRow,
        dropPoint: GeoPoint,
        wanted: Set<SkuId>,
        exclude: Set<StockistId> = emptySet(),
    ): List<RankedStockist> {
        val now = context.now()
        val zone = context.zone(cityId)
        val since =
            LocalDate
                .ofInstant(now, zone)
                .withDayOfMonth(1)
                .atStartOfDay(zone)
                .toInstant()
        val monthly = assignments.monthlyOrdersByStockist(areaId, since)
        val eligible =
            context
                .assignableStockists(cityId)
                .filter { it.areaId == areaId && it.id !in exclude }
                .filter { s ->
                    val availability = context.availabilityOf(s)
                    availability.availableOn(slot.date) && availability.hasCapacity(assignments.countInSlot(s.id, slot.id))
                }
        val candidates =
            eligible.map { s ->
                Candidate(
                    s.id.value,
                    GeoDistance.meters(s.location.latitude, s.location.longitude, dropPoint.latitude, dropPoint.longitude),
                    monthly[s.id] ?: 0,
                    assignments.onTimeBps(s.id, now),
                    inventory.latestCountAccuracyBps(s.id),
                )
            }
        val byId = eligible.associateBy { it.id.value }
        return StockistScoring.rank(candidates, context.weights(cityId)).map { scored ->
            val stockist = requireNotNull(byId[scored.candidate.stockistId])
            RankedStockist(stockist, scored, wanted.associateWith { inventory.availabilityAtStockist(it, stockist.id) })
        }
    }
}
