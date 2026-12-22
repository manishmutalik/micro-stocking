// Events orders reacts to: PaymentCaptured (handover module 4 consumes it) and StockReleased (the
// checkout hold lapsed before payment). Module: orders (module 4). Rules: ORD-02, INV-05.

package com.microstock.orders.application

import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderCancelled
import com.microstock.orders.api.OrderPaid
import com.microstock.orders.api.OrderStatusChanged
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.payments.api.PaymentsApi
import com.microstock.payments.api.RefundChargedTo
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.OrderId
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/** Moves orders along when payments and inventory report back. */
@Component
class OrderLifecycleHandler(
    private val orders: JdbcOrders,
    private val payments: PaymentsApi,
    private val outbox: EventOutbox,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "orders.payments-and-stock"
    override val eventTypes = setOf("PaymentCaptured", "StockReleased")

    override fun handle(event: PublishedEvent) {
        val orderId = objectMapper.readTree(event.payloadJson)["orderId"]?.asString()?.let(OrderId::parse) ?: return
        val order = orders.find(orderId, lock = true) ?: return
        when (event.eventType) {
            "PaymentCaptured" -> paid(order)
            "StockReleased" -> holdLapsed(order)
        }
    }

    // ORD-02: the order counts only once paid. A payment that arrives after the order was cancelled
    // is refunded in full rather than left with the network.
    private fun paid(order: OrderRow) {
        when (order.status) {
            OrderStatus.PLACED -> {
                move(order, OrderStatus.PAID, "Payment received")
                outbox.append(ORDERS_MODULE, OrderPaid(order.id, order.brandId, order.cityId))
            }
            OrderStatus.CANCELLED -> payments.refund(order.id, order.total, "Paid after the order was cancelled", RefundChargedTo.BRAND)
            else -> Unit
        }
    }

    // INV-05: an unpaid checkout's hold expired, so the order is cancelled and its payment closed.
    private fun holdLapsed(order: OrderRow) {
        if (order.status != OrderStatus.PLACED) return
        move(order, OrderStatus.CANCELLED, "Payment not completed in time")
        payments.cancel(order.id)
        outbox.append(ORDERS_MODULE, OrderCancelled(order.id, order.brandId, "Payment not completed in time", order.cityId))
    }

    private fun move(
        order: OrderRow,
        to: OrderStatus,
        note: String,
    ) {
        check(order.status.canMoveTo(to)) { "Order ${order.id} can't move from ${order.status} to $to" }
        orders.updateStatus(order, to, note)
        outbox.append(ORDERS_MODULE, OrderStatusChanged(order.id, order.brandId, order.status.name, to.name, order.cityId))
    }
}
