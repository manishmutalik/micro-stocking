// The one interface every carrier implements (handover module 6). Carrier quirks stay inside the
// adapter; the rest of the system never calls a carrier directly. Module: delivery (module 6).
// Rules: DLV-01 (book must be idempotent), DLV-03 (webhooks parsed into our model), DLV-05.

package com.microstock.delivery.domain

import com.microstock.shared.api.geo.GeoPoint
import java.time.Instant

/**
 * One implementation per carrier. Keep carrier-specific quirks inside the adapter.
 *
 * @property code the carrier's code, e.g. `porter`
 */
interface CarrierAdapter {
    /** Carrier code used in the `carriers` table and webhook URLs. */
    val code: String

    /** Price and serviceability for a pickup and one or more drops; null price when the carrier gives no quote. */
    fun quote(request: TripRequest): CarrierQuote

    /** Book the trip; must be idempotent on request.idempotencyKey. */
    fun book(request: TripRequest): CarrierBookingResult

    /** Cancels a booking. */
    fun cancel(externalBookingId: String): CancelResult

    /**
     * Turn a raw webhook into our status model.
     *
     * @throws WebhookRejectedException when the signature doesn't verify or the payload can't be read
     */
    fun parseWebhook(
        payload: String,
        headers: Map<String, String>,
    ): DeliveryUpdate

    /** Whether this carrier accepts several drops in one booking. */
    val supportsMultiDrop: Boolean
}

/**
 * A trip to quote or book.
 *
 * @property idempotencyKey the same key always yields the same booking (DLV-01)
 * @property manualReference for a carrier booked by hand (DLV-05): the booking ID ops typed in
 * @property manualPricePaise for a manual booking: the price the carrier app showed
 */
data class TripRequest(
    val tripCode: String,
    val pickup: GeoPoint,
    val drops: List<GeoPoint>,
    val readyAt: Instant,
    val idempotencyKey: String,
    val manualReference: String? = null,
    val manualPricePaise: Long? = null,
)

/**
 * A carrier's answer to a quote.
 *
 * @property serviceable false when the carrier can't do this trip (too far, too many drops)
 * @property pricePaise null when the carrier gives no quote (manual carriers)
 */
data class CarrierQuote(
    val serviceable: Boolean,
    val pricePaise: Long?,
)

/** A booking the carrier accepted. */
data class CarrierBookingResult(
    val externalId: String,
    val pricePaise: Long?,
)

/** Result of a cancellation. */
data class CancelResult(
    val cancelled: Boolean,
    val chargePaise: Long?,
)

/** Delivery statuses in our model. */
enum class DeliveryStatus { PICKED_UP, OUT_FOR_DELIVERY, DELIVERED, FAILED }

/**
 * One carrier webhook in our model.
 *
 * @property externalEventId the carrier's event ID, used to de-duplicate (DLV-03)
 * @property dropSequence which drop of a multi-drop trip it is about; null = the whole trip
 * @property photoUrl the rider's proof photo (DLV-02)
 * @property otpVerified whether the customer's OTP was checked (DLV-02)
 * @property failureCause for a failed delivery, the cause the carrier reported (DLV-04)
 * @property chargePaise what the carrier charges for this event (for example a failed attempt)
 */
data class DeliveryUpdate(
    val externalEventId: String,
    val externalBookingId: String,
    val status: DeliveryStatus,
    val dropSequence: Int?,
    val photoUrl: String?,
    val otpVerified: Boolean,
    val failureCause: FailureCause?,
    val chargePaise: Long?,
    val note: String?,
    val occurredAt: Instant,
)

/** A webhook that can't be trusted or read. */
class WebhookRejectedException(
    message: String,
) : RuntimeException(message)

/** Thrown by an adapter when the carrier refuses or can't take a booking (DLV-01 then tries the next one). */
class CarrierBookingException(
    message: String,
) : RuntimeException(message)
