// REST endpoints of the delivery module (module 6): carrier webhooks, manual trip booking (early pilot),
// the stockist's handover, failed-delivery resolution and the test carrier's simulator.
// Rules: DLV-02, DLV-03, DLV-04, DLV-05, OPS-01, STK-04.

package com.microstock.delivery.web

import com.microstock.delivery.application.BookingService
import com.microstock.delivery.application.BookingView
import com.microstock.delivery.application.DeliveryUpdatesService
import com.microstock.delivery.application.ManualBookingInput
import com.microstock.delivery.application.WebhookOutcome
import com.microstock.delivery.domain.DeliveryStatus
import com.microstock.delivery.domain.FailureCause
import com.microstock.delivery.domain.WebhookRejectedException
import com.microstock.delivery.infrastructure.CarrierRow
import com.microstock.delivery.infrastructure.FakeCarrierAdapter
import com.microstock.delivery.infrastructure.JdbcDelivery
import com.microstock.dispatch.api.DispatchApi
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.TripId
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper
import java.util.UUID

/** Body of `POST /trips/{id}/handover`: the handover photo key from `POST /stock-photos`. */
data class HandoverBody(
    val photoKey: String?,
)

/** Body of `POST /failed-deliveries/{id}/resolve` (DLV-04; OPS-01 note). */
data class ResolveFailureBody(
    val cause: FailureCause,
    val note: String?,
)

/** Body of `POST /carriers/fake/simulate`: a webhook the test carrier should send. */
data class SimulateBody(
    val tripId: UUID,
    val status: DeliveryStatus,
    val dropSequence: Int? = null,
    val failureCause: FailureCause? = null,
    val withPhoto: Boolean = true,
    val otpVerified: Boolean = true,
)

/** Answer to a webhook. */
data class WebhookAnswer(
    val outcome: WebhookOutcome,
)

/** Carrier webhooks: one endpoint per carrier, signature checked by its adapter (DLV-03). Public. */
@RestController
@RequestMapping("/api/v1/carriers")
class CarrierWebhookController(
    private val updates: DeliveryUpdatesService,
    private val store: JdbcDelivery,
    private val fake: FakeCarrierAdapter,
    private val dispatch: DispatchApi,
    private val bookings: BookingService,
    private val objectMapper: ObjectMapper,
) {
    /** DLV-03: receives a carrier's webhook; a repeat of the same event changes nothing. */
    @PostMapping("/{code}/webhook")
    fun webhook(
        @PathVariable code: String,
        @RequestBody payload: String,
        request: HttpServletRequest,
    ): ResponseEntity<WebhookAnswer> {
        if (!bookings.hasAdapter(code)) throw NotFoundException("Carrier", code)
        val headers = request.headerNames.toList().associateWith { request.getHeader(it) }
        return try {
            ResponseEntity.ok(WebhookAnswer(updates.webhook(code, payload, headers)))
        } catch (e: WebhookRejectedException) {
            throw DomainException(ErrorCode.UNAUTHENTICATED, e.message ?: "Webhook rejected", cause = e)
        }
    }

    /** The carriers of a city (ops). */
    @GetMapping
    fun list(
        @RequestParam cityId: UUID,
    ): List<CarrierRow> {
        if (!CurrentUser.require().hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can see carriers.")
        return store.carriers(CityId(cityId), enabledOnly = false)
    }

    /**
     * Makes the test carrier send a signed webhook for a trip (ops, local and demo only): picked up,
     * delivered with or without proof (DLV-02), or failed with a cause (DLV-04).
     */
    @PostMapping("/fake/simulate")
    fun simulate(
        @RequestBody body: SimulateBody,
    ): WebhookAnswer {
        if (!CurrentUser.require().hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can simulate the test carrier.")
        val booking =
            bookings.bookingFor(TripId(body.tripId))?.takeIf { it.carrierCode == FakeCarrierAdapter.CODE }
                ?: throw ValidationException("This trip isn't booked with the test carrier.")
        dispatch.trip(TripId(body.tripId)) ?: throw NotFoundException("Trip", body.tripId)
        val payload =
            objectMapper.writeValueAsString(
                mapOf(
                    "eventId" to UUID.randomUUID().toString(),
                    "bookingId" to booking.externalId,
                    "status" to body.status.name,
                    "dropSequence" to body.dropSequence,
                    "photoUrl" to if (body.withPhoto) "https://fake-carrier.invalid/pod/${UUID.randomUUID()}.jpg" else null,
                    "otpVerified" to body.otpVerified,
                    "failureCause" to body.failureCause?.name,
                ),
            )
        return WebhookAnswer(
            updates.webhook(
                FakeCarrierAdapter.CODE,
                payload,
                mapOf(
                    FakeCarrierAdapter.SIGNATURE_HEADER to fake.sign(payload),
                ),
            ),
        )
    }
}

/** Trips: manual booking (ops), the booking, and the stockist's handover. */
@RestController
@RequestMapping("/api/v1")
class TripsController(
    private val bookings: BookingService,
    private val updates: DeliveryUpdatesService,
) {
    /** DLV-05: ops book a trip (manual carriers: enter the carrier app's booking ID and price). */
    @PostMapping("/trips/{tripId}/book")
    fun book(
        @PathVariable tripId: UUID,
        @RequestBody body: ManualBookingInput,
    ): BookingView = bookings.manualBook(CurrentUser.require(), TripId(tripId), body)

    /** The trip's live booking (204 when not booked yet). */
    @GetMapping("/trips/{tripId}/booking")
    fun booking(
        @PathVariable tripId: UUID,
    ): ResponseEntity<BookingView> {
        CurrentUser.require()
        return bookings.bookingFor(TripId(tripId))?.let { ResponseEntity.ok(it) } ?: ResponseEntity.noContent().build()
    }

    /** The stockist handed the packs to the rider, with a handover photo (design K4). */
    @PostMapping("/trips/{tripId}/handover")
    fun handover(
        @PathVariable tripId: UUID,
        @RequestBody body: HandoverBody,
    ): BookingView = updates.handover(CurrentUser.require(), TripId(tripId), body.photoKey)

    /** DLV-04: confirms a failed delivery's cause and closes it. */
    @PostMapping("/failed-deliveries/{id}/resolve")
    fun resolveFailure(
        @PathVariable id: UUID,
        @RequestBody body: ResolveFailureBody,
    ): ResponseEntity<Void> {
        updates.resolveFailure(CurrentUser.require(), id, body.cause, body.note)
        return ResponseEntity.noContent().build()
    }
}
