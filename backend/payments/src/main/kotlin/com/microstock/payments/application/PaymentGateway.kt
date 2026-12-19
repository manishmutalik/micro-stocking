// The port to a payment gateway, and the demo gateway used until a real one is connected.
// Module: payments (module 7). Rules: ORD-02 (UPI or card, prepaid), PAY-07.

package com.microstock.payments.application

import com.microstock.shared.api.money.Money
import java.util.UUID

/**
 * A payment gateway (Razorpay in production).
 *
 * TODO(decision: payment collector): PAY-07 leaves open whether Storefront payments go to the
 * network's gateway account or each brand's own. Both modes go through this port; the mode is the
 * `microstock.payments.collector` property and is stored on every payment.
 */
interface PaymentGateway {
    /** Stored name, e.g. `DEMO`. */
    val name: String

    /** Creates a gateway order for [amount] and returns the gateway's reference for it. */
    fun createOrder(
        amount: Money,
        receipt: String,
    ): String

    /** Refunds [amount] of the captured payment [gatewayRef]; returns the refund's reference. */
    fun refund(
        gatewayRef: String,
        amount: Money,
    ): String
}

/**
 * A stand-in gateway for local development and the hosted demo: payments are "captured" when the
 * Storefront's demo UPI sheet calls `POST /payments/{id}/demo-capture`, and refunds always succeed.
 * Never moves money. TODO(step 4 follow-up): a Razorpay implementation once test keys exist.
 */
class DemoPaymentGateway : PaymentGateway {
    override val name = "DEMO"

    override fun createOrder(
        amount: Money,
        receipt: String,
    ) = "demo_order_${UUID.randomUUID().toString().take(SHORT_ID)}"

    override fun refund(
        gatewayRef: String,
        amount: Money,
    ) = "demo_refund_${UUID.randomUUID().toString().take(SHORT_ID)}"

    private companion object {
        const val SHORT_ID = 12
    }
}
