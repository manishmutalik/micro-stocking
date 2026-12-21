// Events dispatch reacts to (handover module 5 consumes OrderPaid and StockistSuspended; it also
// follows OrderCancelled). Module: dispatch (module 5). Rules: DSP-01, DSP-03, IDN-02.

package com.microstock.dispatch.application

import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/** Confirms assignments when an order is paid, and closes them when it is cancelled. */
@Component
class DispatchOrderEventsHandler(
    private val service: AssignmentService,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "dispatch.orders"
    override val eventTypes = setOf("OrderPaid", "OrderCancelled")

    override fun handle(event: PublishedEvent) {
        val orderId = objectMapper.readTree(event.payloadJson)["orderId"]?.asString()?.let(OrderId::parse) ?: return
        when (event.eventType) {
            "OrderPaid" -> service.orderPaid(orderId)
            "OrderCancelled" -> service.orderCancelled(orderId)
        }
    }
}

/** IDN-02 / DSP-03: a suspended stockist's unpacked paid orders move to other stockists. */
@Component
class DispatchStockistSuspendedHandler(
    private val assignments: JdbcAssignments,
    private val reassigner: Reassigner,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "dispatch.stockist-suspended"
    override val eventTypes = setOf("StockistSuspended")

    override fun handle(event: PublishedEvent) {
        val stockistId = objectMapper.readTree(event.payloadJson)["stockistId"]?.asString()?.let(StockistId::parse) ?: return
        // Unpaid (provisional) parts follow their order: inventory releases the hold and orders cancels it.
        assignments
            .openForStockist(stockistId)
            .filter { it.status == com.microstock.dispatch.domain.AssignmentStatus.ASSIGNED }
            .forEach { reassigner.reassign(it, "Stockist suspended", deadlineMissed = false) }
    }
}
