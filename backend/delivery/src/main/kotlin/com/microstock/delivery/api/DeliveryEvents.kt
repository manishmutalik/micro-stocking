// Events the delivery module publishes (handover module 6: TripBooked, DeliveryStatusChanged,
// DeliveryFailed). Payloads are each class's properties as JSON. Module: delivery (module 6).

package com.microstock.delivery.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.CarrierBookingId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.TripId

/** Name of this module in the outbox. */
const val DELIVERY_MODULE = "delivery"

/** A trip was booked with a carrier, by API or by hand (DLV-05). */
data class TripBooked(
    val tripId: TripId,
    val bookingId: CarrierBookingId,
    val carrierCode: String,
    val manual: Boolean,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "TripBooked"
    override val aggregateType = "Trip"
    override val aggregateId get() = tripId.toString()
}

/**
 * Orders on a trip moved on: `PICKED_UP` (the rider has the packs), `OUT_FOR_DELIVERY`, `DELIVERED` or
 * `FAILED`. [orderIds] are the orders affected.
 */
data class DeliveryStatusChanged(
    val tripId: TripId,
    val orderIds: List<OrderId>,
    val status: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "DeliveryStatusChanged"
    override val aggregateType = "Trip"
    override val aggregateId get() = tripId.toString()
}

/** DLV-04: a delivery failed, with its cause and who pays. */
data class DeliveryFailed(
    val tripId: TripId,
    val orderId: OrderId,
    val cause: String,
    val payer: String,
    val costPaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "DeliveryFailed"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}
