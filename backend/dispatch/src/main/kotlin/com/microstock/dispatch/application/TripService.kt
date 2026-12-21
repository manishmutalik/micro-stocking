// Planning trips for a slot and following them until delivery. Module: dispatch (module 5).
// Rules: DSP-04 (plan a set time before each slot; multi-drop only where the carrier supports it),
// DSP-05 (same address and slot = one drop), DSP-06 (carrier share cap), OPS-01.

package com.microstock.dispatch.application

import com.microstock.dispatch.api.CarrierQuotes
import com.microstock.dispatch.api.DISPATCH_MODULE
import com.microstock.dispatch.api.TripPlanned
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.domain.CarrierChoice
import com.microstock.dispatch.domain.CarrierShare
import com.microstock.dispatch.domain.PackedPart
import com.microstock.dispatch.domain.PlannedTrip
import com.microstock.dispatch.domain.TripGrouping
import com.microstock.dispatch.domain.TripStatus
import com.microstock.dispatch.infrastructure.AssignmentRow
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.JdbcTrips
import com.microstock.dispatch.infrastructure.SlotRow
import com.microstock.dispatch.infrastructure.TripRow
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.TripId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Trip planning and trip progress. */
@Service
class TripService(
    private val assignments: JdbcAssignments,
    private val trips: JdbcTrips,
    private val quotes: List<CarrierQuotes>,
    private val context: DispatchContext,
    private val outbox: EventOutbox,
) {
    private val random = SecureRandom()

    /**
     * DSP-04: groups the slot's packed parts that have no trip yet into trips, chooses each trip's
     * carrier (DSP-06) and publishes `TripPlanned`. Run by [DispatchJobs] at the planning time, or by ops
     * from the dispatch board. Parts packed later are planned as they come in ([planLatePart]).
     *
     * @return the new trips
     */
    @Transactional
    fun planSlot(slotId: UUID): List<TripRow> {
        val slot = requireNotNull(assignments.findSlot(slotId)) { "Unknown slot $slotId" }
        val created = createTrips(slot, plan(slot, packedWithoutTrip(slot)))
        if (slot.plannedAt == null) assignments.markPlanned(slot.id, context.now())
        return created
    }

    /** DSP-04: a part packed for an express slot, or after its slot was planned, gets a trip at once. */
    fun planLatePart(slotId: UUID) {
        val slot = assignments.findSlot(slotId) ?: return
        if (slot.kind == SlotService.EXPRESS || slot.plannedAt != null) planSlot(slotId)
    }

    /** What planning [slot] would produce now, without saving (the dispatch board's "Ready" column). */
    fun preview(slot: SlotRow): List<PlannedTrip> = plan(slot, packedWithoutTrip(slot))

    /** DSP-06: trips per carrier in a city over the last 7 days. */
    fun carrierTripsLast7Days(
        cityId: CityId,
        now: Instant,
    ): Map<String, Int> = trips.tripsPerCarrierSince(cityId, now.minus(SHARE_WINDOW))

    /** The delivery module booked the trip (DLV-01 may have changed the carrier). */
    @Transactional
    fun booked(
        id: TripId,
        carrierCode: String,
        pricePaise: Long?,
    ) {
        val trip = trips.find(id, forUpdate = true) ?: return
        trips.setBooking(id, carrierCode, pricePaise)
        if (trip.status == TripStatus.PLANNED) trips.updateStatus(id, TripStatus.BOOKED)
    }

    /** The delivery module reports progress for the whole trip or some of its drops. */
    @Transactional
    fun statusChanged(
        id: TripId,
        status: String,
        orderIds: Collection<OrderId>?,
    ) {
        val trip = trips.find(id, forUpdate = true) ?: return
        when (status) {
            "PICKED_UP" -> if (trip.status in setOf(TripStatus.PLANNED, TripStatus.BOOKED)) trips.updateStatus(id, TripStatus.PICKED_UP)
            "DELIVERED", "FAILED" -> {
                trips.updateDrops(id, status, orderIds)
                val drops = trips.drops(id)
                if (drops.none { it.status == "PENDING" }) {
                    trips.updateStatus(id, if (drops.all { it.status == "DELIVERED" }) TripStatus.DELIVERED else TripStatus.FAILED)
                }
            }
            "CANCELLED" -> trips.updateStatus(id, TripStatus.CANCELLED)
        }
    }

    private fun packedWithoutTrip(slot: SlotRow): List<AssignmentRow> {
        val onTrips = trips.assignmentsOnTrips(slot.id)
        return assignments.liveInSlot(slot.id).filter { it.status == AssignmentStatus.PACKED && it.id !in onTrips }
    }

    // DSP-04 / DSP-05 / DSP-06: group and choose carriers, counting the trips chosen in this run.
    private fun plan(
        slot: SlotRow,
        parts: List<AssignmentRow>,
    ): List<PlannedTrip> {
        if (parts.isEmpty()) return emptyList()
        val counts = carrierTripsLast7Days(slot.cityId, context.now()).toMutableMap()
        val cap = context.maxCarrierShareBps(slot.cityId)
        val byStockist = parts.groupBy { it.stockistId.value }
        val chooser = { stockistId: UUID, drops: Int ->
            val pickup = context.stockist(StockistId(stockistId))?.location
            val points = byStockist[stockistId].orEmpty().map { GeoPoint(it.dropLatitude, it.dropLongitude) }.distinct()
            val options =
                if (pickup == null) {
                    emptyList()
                } else {
                    quotes
                        .flatMap { it.options(slot.cityId, pickup, points.take(drops)) }
                        .map { CarrierChoice(it.code, it.supportsMultiDrop, it.quotePaise) }
                }
            CarrierShare.choose(options, counts, cap, needsMultiDrop = drops > 1)?.also { counts.merge(it.code, 1, Int::plus) }
        }
        val packed = parts.map { PackedPart(it.id, it.orderId.value, it.stockistId.value, it.dropKey, it.areaId.value) }
        return TripGrouping.group(packed, chooser)
    }

    private fun createTrips(
        slot: SlotRow,
        planned: List<PlannedTrip>,
    ): List<TripRow> {
        val byId = packedWithoutTrip(slot).associateBy { it.id }
        return planned.map { p ->
            val trip =
                TripRow(
                    TripId.new(),
                    slot.cityId,
                    slot.id,
                    StockistId(p.stockistId),
                    AreaId(p.dropAreaId),
                    p.carrierCode,
                    TripStatus.PLANNED,
                    newTripCode(),
                    null,
                    null,
                    context.now(),
                    null,
                    null,
                )
            trips.insert(trip)
            p.drops.forEachIndexed { i, drop ->
                val first = requireNotNull(byId[drop.parts.first().assignmentId])
                trips.insertDrop(
                    trip,
                    i + 1,
                    drop.dropKey,
                    first.dropLabel,
                    first.dropLatitude,
                    first.dropLongitude,
                    drop.parts.map { it.assignmentId to OrderId(it.orderId) },
                )
            }
            val orderIds = p.drops.flatMap { d -> d.parts.map { OrderId(it.orderId) } }.distinct()
            outbox.append(
                DISPATCH_MODULE,
                TripPlanned(trip.id, slot.id, trip.stockistId, trip.carrierCode, p.drops.size, orderIds, slot.cityId),
            )
            trip
        }
    }

    // A short code for the rider's QR and the stockist's screen, e.g. "T-7KQ2MX".
    private fun newTripCode(): String =
        "T-" + (1..TRIP_CODE_LENGTH).map { TRIP_CODE_CHARS[random.nextInt(TRIP_CODE_CHARS.length)] }.joinToString("")

    private companion object {
        val SHARE_WINDOW: Duration = Duration.ofDays(7) // DSP-06: rolling 7 days, fixed by the rule itself
        const val TRIP_CODE_LENGTH = 6
        const val TRIP_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
