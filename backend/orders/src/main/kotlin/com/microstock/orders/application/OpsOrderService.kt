// What ops can do to an order from the exceptions inbox: cancel it with a full refund, or refund the
// delivery fee. Module: orders (module 4). Rules: ORD-02 (prepaid, so a cancellation refunds), ORD-07,
// OPS-01 (reason required, audited), OPS-02 (ops may refund orders; payouts stay admin-only).

package com.microstock.orders.application

import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderCancelled
import com.microstock.orders.api.OrderStatusChanged
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.payments.api.PaymentStatus
import com.microstock.payments.api.PaymentsApi
import com.microstock.payments.api.RefundChargedTo
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** The order after an ops action. */
data class OpsOrderResult(
    val orderId: OrderId,
    val status: String,
    val refundedPaise: Long,
)

/** Ops order actions. */
@Service
class OpsOrderService(
    private val orders: JdbcOrders,
    private val payments: PaymentsApi,
    private val inbox: ExceptionsInbox,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
) {
    /**
     * Cancels an order that hasn't reached the customer and refunds what is left of its payment. Inventory
     * releases the stock, dispatch closes its assignments and delivery cancels an unpicked booking (all
     * from `OrderCancelled`). Every open inbox entry about the order is resolved.
     *
     * @throws ValidationException without a reason, or once the rider has the order
     */
    @Transactional
    fun cancelAndRefund(
        caller: AuthenticatedUser,
        orderId: OrderId,
        reason: String?,
    ): OpsOrderResult {
        val why = requireReason(caller, reason)
        val order = orders.find(orderId, lock = true) ?: throw NotFoundException("Order", orderId)
        if (order.status in setOf(OrderStatus.PICKED_UP, OrderStatus.DELIVERED, OrderStatus.CANCELLED, OrderStatus.REFUNDED)) {
            throw ValidationException("This order can't be cancelled now.")
        }
        val refunded = refundRest(order, "Cancelled by ops: $why")
        val to = if (order.status.canMoveTo(OrderStatus.CANCELLED)) OrderStatus.CANCELLED else OrderStatus.REFUNDED
        orders.updateStatus(order, to, "Cancelled by ops: $why")
        outbox.append(ORDERS_MODULE, OrderStatusChanged(order.id, order.brandId, order.status.name, to.name, order.cityId))
        outbox.append(ORDERS_MODULE, OrderCancelled(order.id, order.brandId, why, order.cityId))
        inbox
            .forOrder(order.id)
            .filter {
                it.status == "OPEN"
            }.forEach { inbox.resolve(it.id, "Order cancelled and refunded: $why", caller.auditLabel()) }
        audit.record(
            AuditEntry(
                AuditCategory.MONEY,
                "order.cancelled",
                "Order",
                order.id.toString(),
                caller.auditLabel(),
                order.cityId,
                why,
                after =
                    mapOf(
                        "refundedPaise" to refunded,
                    ),
            ),
        )
        return OpsOrderResult(order.id, to.name, refunded)
    }

    /**
     * ORD-07 by hand: refunds the customer's delivery fee (once) and resolves the customer-issue entries
     * about the order.
     *
     * @throws ValidationException without a reason, or when there is no fee left to refund
     */
    @Transactional
    fun refundDeliveryFee(
        caller: AuthenticatedUser,
        orderId: OrderId,
        reason: String?,
    ): OpsOrderResult {
        val why = requireReason(caller, reason)
        val order = orders.find(orderId, lock = true) ?: throw NotFoundException("Order", orderId)
        val payment = payments.forOrder(order.id)
        val refundable = payment?.takeIf { it.status == PaymentStatus.CAPTURED }?.let { it.amountPaise - it.refundedPaise } ?: 0L
        if (order.customerDeliveryFee.paise == 0L || refundable < order.customerDeliveryFee.paise) {
            throw ValidationException("There is no delivery fee left to refund on this order.")
        }
        payments.refund(order.id, order.customerDeliveryFee, "Delivery fee refunded by ops: $why", RefundChargedTo.NETWORK)
        orders.addHistory(order.id, order.cityId, order.status, "Delivery fee refunded")
        inbox.forOrder(order.id).filter { it.status == "OPEN" && it.kind.name == "CUSTOMER_ISSUE" }.forEach {
            inbox.resolve(it.id, "Delivery fee refunded: $why", caller.auditLabel())
        }
        audit.record(
            AuditEntry(
                AuditCategory.MONEY,
                "order.delivery-fee-refunded",
                "Order",
                order.id.toString(),
                caller.auditLabel(),
                order.cityId,
                why,
                after =
                    mapOf(
                        "refundedPaise" to order.customerDeliveryFee.paise,
                    ),
            ),
        )
        return OpsOrderResult(order.id, order.status.name, order.customerDeliveryFee.paise)
    }

    private fun refundRest(
        order: OrderRow,
        reason: String,
    ): Long {
        val payment = payments.forOrder(order.id) ?: return 0
        if (payment.status != PaymentStatus.CAPTURED) {
            payments.cancel(order.id)
            return 0
        }
        val rest = payment.amountPaise - payment.refundedPaise
        if (rest > 0) payments.refund(order.id, Money(rest), reason, RefundChargedTo.BRAND)
        return rest
    }

    // OPS-01: ops actions on money carry a reason.
    private fun requireReason(
        caller: AuthenticatedUser,
        reason: String?,
    ): String {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can change orders.")
        return reason?.trim()?.ifBlank { null } ?: throw ValidationException("Please give a reason.", mapOf("field" to "reason"))
    }
}
