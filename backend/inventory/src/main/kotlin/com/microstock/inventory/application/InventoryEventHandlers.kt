// Events inventory reacts to (handover module 3: OrderPaid, OrderCancelled, StockistSuspended).
// Module: inventory (module 3). Rules: INV-04 (a paid order's hold is confirmed), IDN-02 (a suspended
// stockist's unpaid holds are released so checkouts move elsewhere).
// Orders arrives in build step 4; until then these handlers read the order ID from the payload's
// `orderId` field, which the orders events must carry.

package com.microstock.inventory.application

import com.microstock.inventory.api.ReservationStatus
import com.microstock.inventory.infrastructure.JdbcReservations
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/** Confirms the order's hold when it is paid, and releases it when the order is cancelled. */
@Component
class OrderEventsHandler(
    private val reservations: JdbcReservations,
    private val service: ReservationService,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "inventory.orders"
    override val eventTypes = setOf("OrderPaid", "OrderCancelled")

    override fun handle(event: PublishedEvent) {
        val orderId = objectMapper.readTree(event.payloadJson)["orderId"]?.asString()?.let(OrderId::parse) ?: return
        // An order can hold stock at several stockists (DSP-02 split), so every open hold is handled.
        reservations.forOrder(orderId).forEach { reservation ->
            when {
                event.eventType == "OrderPaid" && reservation.status == ReservationStatus.ACTIVE -> service.confirm(reservation.id)
                event.eventType == "OrderCancelled" -> service.release(reservation.id, "Order cancelled")
            }
        }
    }
}

/**
 * When a stockist is suspended, releases their unpaid holds and records in the audit log that their
 * stock needs moving; ops plan the transfers from the console.
 */
@Component
class StockistSuspendedHandler(
    private val reservations: JdbcReservations,
    private val service: ReservationService,
    private val audit: AuditLog,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "inventory.stockist-suspended"
    override val eventTypes = setOf("StockistSuspended")

    override fun handle(event: PublishedEvent) {
        val stockistId = objectMapper.readTree(event.payloadJson)["stockistId"]?.asString()?.let(StockistId::parse) ?: return
        reservations.activeAtStockist(stockistId).forEach { service.release(it, "Stockist suspended") }
        audit.record(
            AuditEntry(
                AuditCategory.STOCK,
                "stock.transfer-needed",
                "Stockist",
                stockistId.toString(),
                "system:inventory",
                event.cityId,
                "Stockist suspended: plan transfers of their stock",
            ),
        )
    }
}
