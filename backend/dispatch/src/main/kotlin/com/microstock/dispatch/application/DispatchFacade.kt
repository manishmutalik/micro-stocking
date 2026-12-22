// Implements the dispatch module's public API (module 5) for orders and delivery.
// Rules: DSP-01, DSP-02, DSP-03, DSP-06.

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DispatchApi
import com.microstock.dispatch.api.DispatchProgress
import com.microstock.dispatch.api.OrderPartView
import com.microstock.dispatch.api.OrderPlan
import com.microstock.dispatch.api.OrderPlanRequest
import com.microstock.dispatch.api.PackingRecord
import com.microstock.dispatch.api.TripDetails
import com.microstock.dispatch.api.TripDropDetails
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.domain.TripStatus
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.JdbcTrips
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.TripId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** [DispatchApi] for the other modules. */
@Service
class DispatchFacade(
    private val assignmentService: AssignmentService,
    private val tripService: TripService,
    private val assignments: JdbcAssignments,
    private val trips: JdbcTrips,
    private val context: DispatchContext,
) : DispatchApi {
    override fun planOrder(request: OrderPlanRequest): OrderPlan = assignmentService.plan(request)

    override fun orderRescheduled(
        orderId: OrderId,
        slotDate: LocalDate,
        windowStart: LocalTime,
        windowEnd: LocalTime,
    ) = assignmentService.rescheduled(orderId, slotDate, windowStart, windowEnd)

    @Transactional(readOnly = true)
    override fun partsForOrder(orderId: OrderId): List<OrderPartView> =
        assignments.liveForOrder(orderId).map { row ->
            OrderPartView(
                stockistId = row.stockistId,
                status = row.status.name,
                units = assignments.lines(row.id).sumOf { it.quantity },
                packDeadline = row.packDeadline,
                slotStartsAt = assignments.findSlot(row.slotId)?.startsAt ?: row.packDeadline,
            )
        }

    @Transactional(readOnly = true)
    override fun progress(orderId: OrderId): DispatchProgress? {
        val live = assignments.liveForOrder(orderId)
        if (live.isEmpty()) return null
        val orderTrips = trips.forOrder(orderId)
        val drops = trips.dropStatusesForOrder(orderId)
        return DispatchProgress(
            parts = live.size,
            assigned = live.count { it.status == AssignmentStatus.ASSIGNED || it.status == AssignmentStatus.PACKED },
            packed = live.count { it.status == AssignmentStatus.PACKED },
            pickedUp = orderTrips.count { it.status in setOf(TripStatus.PICKED_UP, TripStatus.DELIVERED, TripStatus.FAILED) },
            delivered = drops.count { it == "DELIVERED" },
            failed = drops.count { it == "FAILED" },
        )
    }

    @Transactional(readOnly = true)
    override fun packingRecord(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
    ): PackingRecord = assignments.packingRecord(stockistId, from, until, context.now())

    @Transactional(readOnly = true)
    override fun tripsForOrder(orderId: OrderId): List<TripId> = trips.forOrder(orderId).map { it.id }

    @Transactional(readOnly = true)
    override fun trip(id: TripId): TripDetails? {
        val trip = trips.find(id) ?: return null
        val pickup = context.stockist(trip.stockistId)?.location ?: return null
        val slot = requireNotNull(assignments.findSlot(trip.slotId))
        val drops =
            trips.drops(id).map { d ->
                val value =
                    d.assignmentIds
                        .mapNotNull { assignments.find(it) }
                        .distinctBy { it.orderId }
                        .sumOf { it.orderValuePaise }
                TripDropDetails(d.sequence, d.label, GeoPoint(d.latitude, d.longitude), d.orderIds, value, d.status)
            }
        return TripDetails(
            trip.id,
            trip.cityId,
            trip.tripCode,
            trip.stockistId,
            pickup,
            trip.carrierCode,
            trip.status.name,
            slot.startsAt,
            drops,
        )
    }

    @Transactional(readOnly = true)
    override fun carrierTripsLast7Days(
        cityId: CityId,
        now: Instant,
    ): Map<String, Int> = tripService.carrierTripsLast7Days(cityId, now)

    override fun tripBooked(
        id: TripId,
        carrierCode: String,
        pricePaise: Long?,
    ) = tripService.booked(id, carrierCode, pricePaise)

    override fun tripStatusChanged(
        id: TripId,
        status: String,
        orderIds: Collection<OrderId>?,
    ) = tripService.statusChanged(id, status, orderIds)
}
