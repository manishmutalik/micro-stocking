// Order status from dispatch and delivery events (handover module 4 consumes StockistAssigned,
// OrderPacked and DeliveryStatusChanged). Module: orders (module 4). Rules: DSP-01, DSP-02, DLV-04.

package com.microstock.orders.application

import com.microstock.dispatch.api.DispatchApi
import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderStatusChanged
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.OrderId
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/**
 * Moves orders along the life cycle as they are assigned, packed, picked up and delivered:
 * `PAID` → `ASSIGNED` → `PACKED` → `PICKED_UP` → `DELIVERED` (or `FAILED_DELIVERY`). A split order
 * (DSP-02) is picked up when its first part is, and delivered only when every part is.
 */
@Component
class OrderDispatchHandler(
    private val orders: JdbcOrders,
    private val dispatch: DispatchApi,
    private val outbox: EventOutbox,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "orders.dispatch-and-delivery"
    override val eventTypes = setOf("StockistAssigned", "OrderPacked", "DeliveryStatusChanged")

    override fun handle(event: PublishedEvent) {
        val json = objectMapper.readTree(event.payloadJson)
        when (event.eventType) {
            "StockistAssigned" ->
                json["orderId"]?.asString()?.let {
                    on(
                        OrderId.parse(it),
                        OrderStatus.ASSIGNED,
                        "A stockist is packing your order",
                    )
                }
            "OrderPacked" ->
                json["orderId"]?.asString()?.let {
                    on(
                        OrderId.parse(it),
                        OrderStatus.PACKED,
                        "Packed and ready for the rider",
                    )
                }
            "DeliveryStatusChanged" -> {
                val status = json["status"]?.asString() ?: return
                json["orderIds"]?.forEach { delivery(OrderId.parse(it.asString()), status) }
            }
        }
    }

    private fun delivery(
        orderId: OrderId,
        status: String,
    ) {
        when (status) {
            "PICKED_UP" -> on(orderId, OrderStatus.PICKED_UP, "The rider has your order")
            "DELIVERED" -> {
                val progress = dispatch.progress(orderId)
                if (progress == null || progress.delivered >= progress.parts) on(orderId, OrderStatus.DELIVERED, "Delivered")
            }
            "FAILED" -> on(orderId, OrderStatus.FAILED_DELIVERY, "The delivery couldn't be completed")
        }
    }

    // Applies a move only when the life cycle allows it, so late or repeated events change nothing.
    private fun on(
        orderId: OrderId,
        to: OrderStatus,
        note: String,
    ) {
        val order: OrderRow = orders.find(orderId, lock = true) ?: return
        if (order.status == to || !order.status.canMoveTo(to)) return
        orders.updateStatus(order, to, note)
        outbox.append(ORDERS_MODULE, OrderStatusChanged(order.id, order.brandId, order.status.name, to.name, order.cityId))
    }
}
