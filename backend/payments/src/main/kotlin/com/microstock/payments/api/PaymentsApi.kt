// Public interface of the payments module (module 7) for orders: start a payment for an order and
// refund part of it. Rules: ORD-02 (prepaid only), PAY-01 (integer paise), PAY-07 (who collects).

package com.microstock.payments.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.PaymentId
import com.microstock.shared.api.money.Money
import java.util.UUID

/** What other modules may ask payments. */
interface PaymentsApi {
    /**
     * Starts the payment of [amount] for [orderId] at the configured gateway. Calling again for the
     * same order returns the existing payment.
     */
    fun start(
        orderId: OrderId,
        brandId: BrandId,
        cityId: CityId,
        amount: Money,
    ): PaymentSummary

    /** The payment of [orderId], or null. */
    fun forOrder(orderId: OrderId): PaymentSummary?

    /**
     * Refunds [amount] of the order's captured payment (ORD-07 automatic fixes, cancellations).
     *
     * @throws com.microstock.shared.api.errors.DomainException with CONFLICT if nothing captured is left to refund
     */
    fun refund(
        orderId: OrderId,
        amount: Money,
        reason: String,
    ): RefundSummary

    /** Cancels a payment that was never captured (abandoned checkout). Does nothing otherwise. */
    fun cancel(orderId: OrderId)
}

/** Payment status. ORD-02: an order ships only once its payment is `CAPTURED`. */
enum class PaymentStatus { CREATED, CAPTURED, FAILED, CANCELLED }

/**
 * A payment as other modules and the Storefront see it.
 *
 * @property gateway `DEMO` or `RAZORPAY`
 * @property gatewayRef the gateway's own ID, which the Storefront's payment step opens
 * @property refundedPaise total refunded so far
 */
data class PaymentSummary(
    val id: PaymentId,
    val orderId: OrderId,
    val amountPaise: Long,
    val gateway: String,
    val gatewayRef: String,
    val status: PaymentStatus,
    val method: String?,
    val refundedPaise: Long,
)

/** A refund. */
data class RefundSummary(
    val id: UUID,
    val amountPaise: Long,
    val reason: String,
    val status: String,
)

/** The customer's payment was captured: orders marks the order paid. */
data class PaymentCaptured(
    val paymentId: PaymentId,
    val orderId: OrderId,
    val amountPaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "PaymentCaptured"
    override val aggregateType = "Payment"
    override val aggregateId get() = paymentId.toString()
}

/** The payment failed at the gateway. */
data class PaymentFailed(
    val paymentId: PaymentId,
    val orderId: OrderId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "PaymentFailed"
    override val aggregateType = "Payment"
    override val aggregateId get() = paymentId.toString()
}

/** Money went back to the customer. */
data class RefundIssued(
    val refundId: UUID,
    val paymentId: PaymentId,
    val orderId: OrderId,
    val amountPaise: Long,
    val reason: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "RefundIssued"
    override val aggregateType = "Payment"
    override val aggregateId get() = paymentId.toString()
}

/** Name of this module in the outbox. */
const val PAYMENTS_MODULE = "payments"
