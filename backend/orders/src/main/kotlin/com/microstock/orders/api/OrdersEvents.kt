// Events the orders module publishes (handover module 4). Payloads carry `orderId`, which inventory's
// handlers read. Module: orders (module 4).

package com.microstock.orders.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId

/** Name of this module in the outbox. */
const val ORDERS_MODULE = "orders"

/** A customer placed an order and its stock is held; payment is pending. */
data class OrderPlaced(
    val orderId: OrderId,
    val brandId: BrandId,
    val totalPaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderPlaced"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** The order's payment was captured. Inventory confirms the hold (INV-04). */
data class OrderPaid(
    val orderId: OrderId,
    val brandId: BrandId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderPaid"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** The order was cancelled (for example the checkout hold expired before payment). */
data class OrderCancelled(
    val orderId: OrderId,
    val brandId: BrandId,
    val reason: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderCancelled"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** Any change of status. */
data class OrderStatusChanged(
    val orderId: OrderId,
    val brandId: BrandId,
    val from: String,
    val to: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderStatusChanged"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}

/** A customer reported a problem from the tracking page (ORD-07). */
data class OrderIssueReported(
    val orderId: OrderId,
    val brandId: BrandId,
    val kind: String,
    val resolution: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "OrderIssueReported"
    override val aggregateType = "Order"
    override val aggregateId get() = orderId.toString()
}
