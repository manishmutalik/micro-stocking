// Events the dispatch module publishes (handover module 5: StockistAssigned, AssignmentFailed,
// TripPlanned; plus OrderPacked, which the orders module consumes, and PackDeadlineMissed, which
// notifications consumes for the stockist's reminder). Payloads are each class's properties
// as JSON. Module: dispatch (module 5).

package com.microstock.dispatch.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.TripId
import java.time.Instant
import java.util.UUID

/** Name of this module in the outbox. */
const val DISPATCH_MODULE = "dispatch"

/** DSP-01: every part of a paid order has a stockist. [stockistIds] has one entry per part (DSP-02). */
data class StockistAssigned(
    val orderId: OrderId,
    val brandId: BrandId,
    val stockistIds: List<StockistId>,
    val reassigned: Boolean,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockistAssigned"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** DSP-02 / DSP-03: nobody can pack (part of) a paid order; it waits in the ops exceptions inbox. */
data class AssignmentFailed(
    val orderId: OrderId,
    val brandId: BrandId,
    val reason: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "AssignmentFailed"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/**
 * DSP-03: [stockistId] missed the pack deadline of their part of the order. [reassigned] is true when
 * another stockist took the part over; otherwise it went to the ops exceptions inbox (and
 * `AssignmentFailed` follows).
 */
data class PackDeadlineMissed(
    val orderId: OrderId,
    val brandId: BrandId,
    val stockistId: StockistId,
    val packDeadline: Instant,
    val reassigned: Boolean,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "PackDeadlineMissed"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** Every part of the order is packed (the pack photo is taken and the stock picked). */
data class OrderPacked(
    val orderId: OrderId,
    val brandId: BrandId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderPacked"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** DSP-04: a trip was planned for a slot; the delivery module books it with [carrierCode]. */
data class TripPlanned(
    val tripId: TripId,
    val slotId: UUID,
    val stockistId: StockistId,
    val carrierCode: String?,
    val drops: Int,
    val orderIds: List<OrderId>,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "TripPlanned"
    override val aggregateType = "Trip"
    override val aggregateId get() = tripId.toString()
}
