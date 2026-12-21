// Booking trips with carriers: automatically through API adapters, or recorded by hand (DLV-05).
// Module: delivery (module 6). Rules: DLV-01 (cheapest carrier that can serve the trip, under the
// DSP-06 cap; on failure try the next one), DLV-05, OPS-01 (manual bookings audited).

package com.microstock.delivery.application

import com.microstock.delivery.api.DELIVERY_MODULE
import com.microstock.delivery.api.TripBooked
import com.microstock.delivery.domain.BookingAttempts
import com.microstock.delivery.domain.CarrierAdapter
import com.microstock.delivery.domain.CarrierBookingException
import com.microstock.delivery.domain.CarrierBookingResult
import com.microstock.delivery.domain.TripRequest
import com.microstock.delivery.infrastructure.BookingRow
import com.microstock.delivery.infrastructure.CarrierRow
import com.microstock.delivery.infrastructure.JdbcDelivery
import com.microstock.dispatch.api.DispatchApi
import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.api.TripDetails
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.CarrierBookingId
import com.microstock.shared.api.ids.TripId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** A trip's booking as ops and the stockist app see it. */
data class BookingView(
    val id: CarrierBookingId,
    val tripId: TripId,
    val carrierCode: String,
    val externalId: String?,
    val pricePaise: Long?,
    val status: String,
    val bookedBy: String,
    val failureReason: String?,
)

/** Body of `POST /trips/{id}/book` (manual booking in the early pilot, DLV-05). */
data class ManualBookingInput(
    val carrierCode: String,
    val externalId: String? = null,
    val pricePaise: Long? = null,
    val reason: String? = null,
)

/** Booking use cases. */
@Service
class BookingService(
    private val store: JdbcDelivery,
    private val adapters: List<CarrierAdapter>,
    private val dispatch: DispatchApi,
    private val settings: SettingsService,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
    private val clock: Clock,
) {
    /**
     * DLV-01: books a newly planned trip automatically when its carrier (or a fallback) takes API
     * bookings. The planned carrier goes first, then the others cheapest first within the DSP-06 cap.
     * A trip whose carrier is booked by hand waits on the dispatch board for ops (DLV-05).
     */
    @Transactional
    fun autoBook(tripId: TripId) {
        val trip = dispatch.trip(tripId) ?: return
        if (trip.status != "PLANNED" || store.liveForTrip(tripId) != null) return
        val carriers = store.carriers(trip.cityId).associateBy { it.code }
        if (carriers[trip.carrierCode]?.mode != API) return
        val (booked, failures) = BookingAttempts.bookFirst(fallbackOrder(trip, carriers)) { request(trip, it.code) }
        failures.forEach { (code, why) -> recordFailedAttempt(trip, code, why) }
        booked?.let { (adapter, result) -> recordBooking(trip, adapter.code, result, SYSTEM, manual = false) }
    }

    /**
     * `POST /trips/{id}/book`: ops book a trip (OPS-01: audited). For a manual carrier they first book it
     * in the carrier's app and enter its booking ID and price (DLV-05); for an API carrier the adapter
     * books it.
     *
     * @throws DomainException TRIP_STATE when the trip is already booked or done
     */
    @Transactional
    fun manualBook(
        caller: AuthenticatedUser,
        tripId: TripId,
        input: ManualBookingInput,
    ): BookingView {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can book trips.")
        val trip = dispatch.trip(tripId) ?: throw NotFoundException("Trip", tripId)
        store.liveForTrip(tripId)?.let { return view(it) }
        if (trip.status != "PLANNED") throw DomainException(DispatchErrors.TRIP_STATE, "This trip can't be booked now.")
        val carrier =
            store.carriers(trip.cityId).firstOrNull { it.code == input.carrierCode }
                ?: throw ValidationException("That carrier isn't enabled in this city.", mapOf("field" to "carrierCode"))
        val result = bookByHand(trip, carrier.code, input)
        val booking = recordBooking(trip, carrier.code, result, caller.auditLabel(), manual = carrier.mode == MANUAL)
        audit.record(
            AuditEntry(
                AuditCategory.OPERATIONS,
                "trip.booked",
                "Trip",
                tripId.toString(),
                caller.auditLabel(),
                trip.cityId,
                input.reason,
                after =
                    mapOf(
                        "carrier" to carrier.code,
                        "externalId" to result.externalId,
                        "pricePaise" to result.pricePaise,
                    ),
            ),
        )
        return view(booking)
    }

    // DLV-05: the adapter records the booking ID and price ops typed in (an API adapter books for real).
    private fun bookByHand(
        trip: TripDetails,
        carrierCode: String,
        input: ManualBookingInput,
    ): CarrierBookingResult =
        try {
            adapterFor(
                carrierCode,
            ).book(request(trip, carrierCode).copy(manualReference = input.externalId, manualPricePaise = input.pricePaise))
        } catch (e: CarrierBookingException) {
            throw ValidationException(e.message ?: "The carrier refused the booking.", mapOf("field" to "externalId"), e)
        }

    /** The trip's live booking, or null. */
    @Transactional(readOnly = true)
    fun bookingFor(tripId: TripId): BookingView? = store.liveForTrip(tripId)?.let(::view)

    /** Cancels a trip's booking that the rider hasn't picked up yet (the order on it was cancelled). */
    @Transactional
    fun cancelIfNotPickedUp(
        tripId: TripId,
        reason: String,
    ) {
        val booking = store.liveForTrip(tripId, forUpdate = true)
        if (booking != null && booking.status != BOOKED) return
        booking?.externalId?.let { adapterFor(booking.carrierCode).cancel(it) }
        booking?.let { store.updateStatus(it.id, "CANCELLED") }
        dispatch.tripStatusChanged(tripId, "CANCELLED", null)
        audit.record(AuditEntry(AuditCategory.OPERATIONS, "trip.cancelled", "Trip", tripId.toString(), SYSTEM, null, reason))
    }

    // DLV-01 / DSP-06: the planned carrier first, then other API carriers cheapest first, skipping any
    // whose share would pass `carrier.maxSharePct`.
    private fun fallbackOrder(
        trip: TripDetails,
        carriers: Map<String, CarrierRow>,
    ): List<CarrierAdapter> {
        val needsMulti = trip.drops.size > 1
        val counts = dispatch.carrierTripsLast7Days(trip.cityId, clock.instant())
        val cap = settings.percent(SettingKey.CARRIER_MAX_SHARE_PCT, trip.cityId).value
        val total = counts.values.sum()
        val others =
            carriers.values
                .filter { it.mode == API && it.code != trip.carrierCode && (!needsMulti || it.supportsMultiDrop) }
                .filter { c -> total == 0 || ((counts[c.code] ?: 0) + 1).toLong() * FULL_BPS / (total + 1) <= cap }
                .map { adapterFor(it.code) }
                .sortedWith(compareBy(nullsLast()) { it.quote(request(trip, it.code)).pricePaise })
        return listOfNotNull(trip.carrierCode?.let(::adapterFor)) + others
    }

    private fun request(
        trip: TripDetails,
        carrierCode: String,
    ) = TripRequest(trip.tripCode, trip.pickup, trip.drops.map { it.location }, trip.slotStartsAt, "${trip.id}:$carrierCode")

    private fun recordBooking(
        trip: TripDetails,
        carrierCode: String,
        result: CarrierBookingResult,
        actor: String,
        manual: Boolean,
    ): BookingRow {
        val row =
            BookingRow(
                CarrierBookingId.new(),
                trip.cityId,
                trip.id,
                carrierCode,
                result.externalId,
                result.pricePaise,
                result.pricePaise,
                BOOKED,
                actor,
                null,
                null,
                null,
                clock.instant(),
            )
        store.insertBooking(row, "${trip.id}:$carrierCode")
        dispatch.tripBooked(trip.id, carrierCode, result.pricePaise)
        outbox.append(DELIVERY_MODULE, TripBooked(trip.id, row.id, carrierCode, manual, trip.cityId))
        return row
    }

    private fun recordFailedAttempt(
        trip: TripDetails,
        carrierCode: String,
        why: String,
    ) {
        val row =
            BookingRow(
                CarrierBookingId.new(),
                trip.cityId,
                trip.id,
                carrierCode,
                null,
                null,
                null,
                "BOOKING_FAILED",
                SYSTEM,
                why,
                null,
                null,
                clock.instant(),
            )
        store.insertBooking(row, "${trip.id}:$carrierCode:failed:${row.id}")
    }

    /** True when an adapter is installed for [code]. */
    fun hasAdapter(code: String): Boolean = adapters.any { it.code == code }

    /** The adapter for a carrier code. @throws IllegalStateException if none is installed */
    fun adapterFor(code: String): CarrierAdapter = adapters.firstOrNull { it.code == code } ?: error("No adapter for carrier $code")

    private fun view(row: BookingRow) =
        BookingView(
            row.id,
            row.tripId,
            row.carrierCode,
            row.externalId,
            row.finalPaise ?: row.quotedPaise,
            row.status,
            row.bookedBy,
            row.failureReason,
        )

    private companion object {
        const val SYSTEM = "system:delivery"
        const val API = "API"
        const val MANUAL = "MANUAL"
        const val BOOKED = "BOOKED"
        const val FULL_BPS = 10_000L
    }
}
