// The stockist's availability (stockist app `availability`, design K5) and today's pickups (stockist
// app `handover`, design K4). Module: dispatch (module 5). Rules: DSP-01, STK-04 (no delivery or
// navigation: the stockist only hands packs to the rider), IDN-03.

package com.microstock.dispatch.application

import com.microstock.dispatch.domain.Availability
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.JdbcAvailability
import com.microstock.dispatch.infrastructure.JdbcTrips
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/**
 * A stockist's availability.
 *
 * @property saved false while the stockist has never set it (the defaults apply)
 */
data class AvailabilityView(
    val stockistId: StockistId,
    val days: List<DayOfWeek>,
    val packFrom: LocalTime,
    val packUntil: LocalTime,
    val maxOrdersPerSlot: Int,
    val leaveFrom: LocalDate?,
    val leaveUntil: LocalDate?,
    val saved: Boolean,
    val updatedAt: Instant?,
)

/** Body of `PUT /stockists/{id}/availability`. */
data class AvailabilityInput(
    val days: List<DayOfWeek>,
    val packFrom: LocalTime,
    val packUntil: LocalTime,
    val maxOrdersPerSlot: Int,
    val leaveFrom: LocalDate? = null,
    val leaveUntil: LocalDate? = null,
)

/**
 * One pickup (trip) for the handover screen. [qrText] is what the rider scans.
 *
 * @property status `PLANNED` (waiting for a carrier), `BOOKED`, `PICKED_UP`, ...
 */
data class PickupView(
    val tripId: UUID,
    val tripCode: String,
    val qrText: String,
    val slotStartsAt: Instant,
    val carrierCode: String?,
    val status: String,
    val orders: List<PickupOrderView>,
)

/** A packed order in a pickup. */
data class PickupOrderView(
    val orderCode: String,
    val brandName: String,
    val ready: Boolean,
)

/** Stockist-facing dispatch use cases. */
@Service
class StockistDispatchService(
    private val availability: JdbcAvailability,
    private val assignments: JdbcAssignments,
    private val trips: JdbcTrips,
    private val context: DispatchContext,
) {
    /** The stockist's availability, or the defaults if never set. */
    @Transactional(readOnly = true)
    fun availability(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): AvailabilityView {
        val stockist = context.stockistFor(caller, stockistId)
        val saved = availability.find(stockistId)
        return view(stockistId, saved?.first ?: context.availabilityOf(stockist), saved != null, saved?.second)
    }

    /**
     * `PUT /stockists/{id}/availability`: sets packing days, hours, orders per slot and leave. Applies to
     * orders placed from now on (DSP-01); orders already assigned stay unless the stockist can't fulfil.
     *
     * @throws ValidationException for an empty day list, hours that end before they start, or bad leave dates
     */
    @Transactional
    fun setAvailability(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        input: AvailabilityInput,
    ): AvailabilityView {
        val stockist = context.stockistFor(caller, stockistId)
        val value =
            try {
                Availability(input.days.toSet(), input.packFrom, input.packUntil, input.maxOrdersPerSlot, input.leaveFrom, input.leaveUntil)
            } catch (e: IllegalArgumentException) {
                throw ValidationException(e.message ?: "Please check the times and dates.", cause = e)
            }
        availability.save(stockistId, stockist.cityId, value, caller.auditLabel())
        return availability(caller, stockistId)
    }

    /** The stockist's pickups for [date] (today and tomorrow when null), with the packed orders in each. */
    @Transactional(readOnly = true)
    fun pickups(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        date: LocalDate?,
    ): List<PickupView> {
        val stockist = context.stockistFor(caller, stockistId)
        val zone = context.zone(stockist.cityId)
        val day = date ?: context.today(stockist.cityId)
        val from = day.atStartOfDay(zone).toInstant()
        val until = day.plusDays(if (date == null) 2 else 1).atStartOfDay(zone).toInstant()
        return trips.forStockist(stockistId, from, until).map { trip ->
            val orders =
                trips.drops(trip.id).flatMap { it.assignmentIds }.mapNotNull { assignments.find(it) }.map {
                    PickupOrderView(it.orderCode, it.brandName, it.packedAt != null)
                }
            val slot = requireNotNull(assignments.findSlot(trip.slotId))
            PickupView(
                trip.id.value,
                trip.tripCode,
                "microstock:trip:${trip.tripCode}",
                slot.startsAt,
                trip.carrierCode,
                trip.status.name,
                orders,
            )
        }
    }

    private fun view(
        id: StockistId,
        a: Availability,
        saved: Boolean,
        updatedAt: Instant?,
    ) = AvailabilityView(id, a.days.sorted(), a.packFrom, a.packUntil, a.maxOrdersPerSlot, a.leaveFrom, a.leaveUntil, saved, updatedAt)
}
