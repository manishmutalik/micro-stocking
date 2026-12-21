// Following deliveries: the stockist's handover to the rider (design K4), carrier webhooks, proof of
// delivery and failed deliveries. Module: delivery (module 6). Rules: DLV-02 (photo, and OTP above
// `delivery.otpRequiredAbove`), DLV-03 (raw, de-duplicated, idempotent), DLV-04 (cause, cost, payer),
// STK-04 (stockists only hand over; they never deliver), OPS-01, OPS-03.

package com.microstock.delivery.application

import com.microstock.delivery.api.DELIVERY_MODULE
import com.microstock.delivery.api.DeliveryFailed
import com.microstock.delivery.api.DeliveryStatusChanged
import com.microstock.delivery.domain.DeliveryStatus
import com.microstock.delivery.domain.DeliveryUpdate
import com.microstock.delivery.domain.FailureCause
import com.microstock.delivery.domain.ProofRules
import com.microstock.delivery.domain.WebhookRejectedException
import com.microstock.delivery.infrastructure.BookingRow
import com.microstock.delivery.infrastructure.JdbcDelivery
import com.microstock.dispatch.api.DispatchApi
import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.api.TripDetails
import com.microstock.dispatch.api.TripDropDetails
import com.microstock.inventory.api.InventoryApi
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.TripId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.util.UUID

/** What a webhook call did (DLV-03). */
enum class WebhookOutcome { APPLIED, DUPLICATE, IGNORED, REJECTED_NO_PROOF, UNKNOWN_BOOKING }

/** Handover, webhooks and failed deliveries. */
@Service
class DeliveryUpdatesService(
    private val store: JdbcDelivery,
    private val bookings: BookingService,
    private val dispatch: DispatchApi,
    private val inventory: InventoryApi,
    private val settings: SettingsService,
    private val inbox: ExceptionsInbox,
    private val outbox: EventOutbox,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) {
    /**
     * The stockist handed the trip's packs to the rider (who scanned the trip QR) and took a handover
     * photo (INV-01). The orders are now picked up. Repeating it changes nothing.
     *
     * @throws DomainException TRIP_STATE unless the trip is booked with a carrier (DLV-05: even manual
     *   bookings are recorded first, so the data is complete)
     */
    @Transactional
    fun handover(
        caller: AuthenticatedUser,
        tripId: TripId,
        photoKey: String?,
    ): BookingView {
        val trip = dispatch.trip(tripId)
        if (trip == null || !caller.canAccessStockist(trip.stockistId)) throw NotFoundException("Pickup", tripId)
        val booking =
            store.liveForTrip(tripId, forUpdate = true)
                ?: throw DomainException(DispatchErrors.TRIP_STATE, "The rider isn't booked yet. Please wait or call ops.")
        if (booking.status != "BOOKED") return requireNotNull(bookings.bookingFor(tripId))
        val owner = if (caller.hasRole(Role.OPS)) null else caller.stockistId
        if (photoKey.isNullOrBlank() || !inventory.photoAttachable(owner, photoKey)) {
            throw ValidationException("Please take the handover photo first.", mapOf("field" to "photoKey"))
        }
        pickedUp(trip, booking, photoKey)
        return requireNotNull(bookings.bookingFor(tripId))
    }

    /**
     * `POST /carriers/{code}/webhook`: DLV-03: the adapter checks the signature and reads the payload;
     * the raw event is stored once per carrier event ID; a repeat changes nothing.
     *
     * @throws WebhookRejectedException for a bad signature or unreadable payload (answered with 401)
     */
    @Transactional
    fun webhook(
        carrierCode: String,
        payload: String,
        headers: Map<String, String>,
    ): WebhookOutcome {
        val update = bookings.adapterFor(carrierCode).parseWebhook(payload, headers)
        if (store.eventCount(carrierCode, update.externalEventId) > 0) return WebhookOutcome.DUPLICATE
        val booking = store.byExternalId(carrierCode, update.externalBookingId)
        val trip = booking?.let { dispatch.trip(it.tripId) }
        if (booking == null || trip == null) {
            // Kept for audit even though we can't match it; the city is unknown, so the nil UUID is used.
            store.insertEvent(
                com.microstock.shared.api.ids
                    .CityId(UUID(0, 0)),
                carrierCode,
                update.externalEventId,
                null,
                payload,
                headersJson(headers),
                WebhookOutcome.UNKNOWN_BOOKING.name,
            )
            return WebhookOutcome.UNKNOWN_BOOKING
        }
        if (!store.insertEvent(
                trip.cityId,
                carrierCode,
                update.externalEventId,
                booking.id,
                payload,
                headersJson(headers),
                WebhookOutcome.APPLIED.name,
            )
        ) {
            return WebhookOutcome.DUPLICATE
        }
        val outcome = apply(trip, booking, update)
        if (outcome != WebhookOutcome.APPLIED) store.setEventOutcome(carrierCode, update.externalEventId, outcome.name)
        return outcome
    }

    /**
     * DLV-04: ops confirm a failed delivery's cause (which sets who pays) and close it; the matching
     * exceptions-inbox entry is resolved (OPS-01: the note is the reason, audited).
     */
    @Transactional
    fun resolveFailure(
        caller: AuthenticatedUser,
        id: UUID,
        cause: FailureCause,
        note: String?,
    ) {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can close failed deliveries.")
        if (note.isNullOrBlank()) throw ValidationException("Please add a note on what was done.", mapOf("field" to "note"))
        val failure = store.failure(id, forUpdate = true) ?: throw NotFoundException("Failed delivery", id)
        store.resolveFailure(id, cause, note.trim(), caller.auditLabel())
        inbox.resolveFor(
            setOf(ExceptionKind.DELIVERY_FAILED),
            "FailedDelivery",
            failure.id.toString(),
            "${cause.label} (${cause.payer}): ${note.trim()}",
            caller.auditLabel(),
        )
    }

    private fun apply(
        trip: TripDetails,
        booking: BookingRow,
        update: DeliveryUpdate,
    ): WebhookOutcome {
        val drops = trip.drops.filter { update.dropSequence == null || it.sequence == update.dropSequence }
        return when (update.status) {
            DeliveryStatus.PICKED_UP ->
                if (booking.status ==
                    "BOOKED"
                ) {
                    pickedUp(trip, booking, null).let { WebhookOutcome.APPLIED }
                } else {
                    WebhookOutcome.IGNORED
                }
            DeliveryStatus.OUT_FOR_DELIVERY -> {
                store.updateStatus(booking.id, "OUT_FOR_DELIVERY")
                publish(trip, drops.flatMap { it.orderIds }, "OUT_FOR_DELIVERY")
                WebhookOutcome.APPLIED
            }
            DeliveryStatus.DELIVERED -> delivered(trip, booking, drops, update)
            DeliveryStatus.FAILED -> failed(trip, booking, drops, update)
        }
    }

    private fun pickedUp(
        trip: TripDetails,
        booking: BookingRow,
        photoKey: String?,
    ) {
        store.markPickedUp(booking.id, photoKey, clock.instant())
        dispatch.tripStatusChanged(trip.id, "PICKED_UP", null)
        publish(trip, trip.drops.flatMap { it.orderIds }, "PICKED_UP")
    }

    // DLV-02: no photo (or no OTP above the limit) means the delivery isn't accepted; ops follow up.
    private fun delivered(
        trip: TripDetails,
        booking: BookingRow,
        drops: List<TripDropDetails>,
        update: DeliveryUpdate,
    ): WebhookOutcome {
        val otpAbove = settings.money(SettingKey.DELIVERY_OTP_REQUIRED_ABOVE, trip.cityId).paise
        val missing =
            drops.firstNotNullOfOrNull {
                ProofRules.missingProof(
                    update.photoUrl,
                    update.otpVerified,
                    it.orderValuePaise,
                    otpAbove,
                )
            }
        if (missing != null) {
            raiseFailure(
                trip,
                drops.flatMap {
                    it.orderIds
                },
                "Proof of delivery missing",
                "$missing Ask ${booking.carrierCode} for proof before closing.",
                "FOLLOW_UP",
                "Ask the carrier for proof",
                "Trip",
                trip.id
                    .toString(),
            )
            return WebhookOutcome.REJECTED_NO_PROOF
        }
        val orderIds = drops.flatMap { it.orderIds }
        orderIds.forEach { store.insertProof(booking, it, requireNotNull(update.photoUrl), update.otpVerified, update.occurredAt) }
        dispatch.tripStatusChanged(trip.id, "DELIVERED", orderIds)
        bookingStatusAfterDrops(trip.id, booking)
        publish(trip, orderIds, "DELIVERED")
        return WebhookOutcome.APPLIED
    }

    // DLV-04: record cause, cost and payer per order; ops confirm the cause from the inbox.
    private fun failed(
        trip: TripDetails,
        booking: BookingRow,
        drops: List<TripDropDetails>,
        update: DeliveryUpdate,
    ): WebhookOutcome {
        val cause = update.failureCause ?: FailureCause.UNKNOWN
        val cost = update.chargePaise ?: 0
        val orderIds = drops.flatMap { it.orderIds }
        orderIds.forEach { orderId ->
            val failureId = store.insertFailure(booking, orderId, cause, cost, update.note)
            outbox.append(DELIVERY_MODULE, DeliveryFailed(trip.id, orderId, cause.name, cause.payer.name, cost, trip.cityId))
            val drop = drops.first { orderId in it.orderIds }
            raiseFailure(
                trip,
                listOf(orderId),
                "Delivery failed",
                "${cause.label} · ${drop.label}" + (
                    update.note?.let {
                        " · $it"
                    } ?: ""
                ),
                "RESOLVE_FAILURE",
                "Confirm cause and close",
                "FailedDelivery",
                failureId.toString(),
                mapOf(
                    "failedDeliveryId" to failureId.toString(),
                    "cause" to cause.name,
                    "payer" to cause.payer.name,
                    "costPaise" to cost,
                ),
            )
        }
        dispatch.tripStatusChanged(trip.id, "FAILED", orderIds)
        bookingStatusAfterDrops(trip.id, booking)
        publish(trip, orderIds, "FAILED")
        return WebhookOutcome.APPLIED
    }

    private fun bookingStatusAfterDrops(
        tripId: TripId,
        booking: BookingRow,
    ) {
        val drops = dispatch.trip(tripId)?.drops.orEmpty()
        if (drops.any { it.status == "PENDING" }) return
        store.updateStatus(
            booking.id,
            if (drops.all { it.status == "DELIVERED" }) {
                "DELIVERED"
            } else if (drops.all { it.status == "FAILED" }) {
                "FAILED"
            } else {
                "PARTLY_FAILED"
            },
        )
    }

    @Suppress("LongParameterList")
    private fun raiseFailure(
        trip: TripDetails,
        orderIds: List<OrderId>,
        title: String,
        detail: String,
        action: String,
        label: String,
        referenceType: String,
        referenceId: String,
        data: Map<String, Any?> = emptyMap(),
    ) {
        inbox.raise(
            NewException(
                cityId = trip.cityId,
                kind = ExceptionKind.DELIVERY_FAILED,
                module = DELIVERY_MODULE,
                referenceType = referenceType,
                referenceId = referenceId,
                orderId = orderIds.singleOrNull(),
                title = "$title · ${trip.tripCode}",
                detail = detail,
                dueAt = trip.slotStartsAt, // OPS-03: deliveries due in the current slot come first
                suggestedAction = action,
                suggestedLabel = label,
                data = data + mapOf("tripId" to trip.id.toString(), "orderIds" to orderIds.map { it.toString() }),
            ),
        )
    }

    private fun publish(
        trip: TripDetails,
        orderIds: List<OrderId>,
        status: String,
    ) {
        if (orderIds.isNotEmpty()) outbox.append(DELIVERY_MODULE, DeliveryStatusChanged(trip.id, orderIds.distinct(), status, trip.cityId))
    }

    private fun headersJson(headers: Map<String, String>): String =
        objectMapper.writeValueAsString(headers.filterKeys { !it.equals("authorization", ignoreCase = true) })
}
