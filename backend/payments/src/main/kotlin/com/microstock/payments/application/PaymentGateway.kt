// The port to a payment gateway, and the demo gateway used until a real one is connected.
// Module: payments (module 7). Rules: ORD-02 (UPI or card, prepaid), PAY-07.

package com.microstock.payments.application

import com.microstock.payments.api.Collector
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.money.Money
import java.util.UUID

/**
 * Whose gateway account a payment goes to (PAY-07): the network's, or that of [brandId].
 *
 * @property brandId the brand that sells; its own account is used when [collector] is `BRAND`
 */
data class GatewayAccount(
    val collector: Collector,
    val brandId: BrandId,
)

/**
 * A payment gateway (Razorpay in production).
 *
 * TODO(decision: payment collector): PAY-07 leaves open whether Storefront payments go to the
 * network's gateway account or each brand's own. Both modes go through this port, which is told the
 * [GatewayAccount] to use; the Business setting `payments.storefrontCollector` picks the mode.
 */
interface PaymentGateway {
    /** Stored name, e.g. `DEMO`. */
    val name: String

    /** Creates a gateway order for [amount] and returns the gateway's reference for it. */
    fun createOrder(
        amount: Money,
        receipt: String,
        account: GatewayAccount,
    ): String

    /** Refunds [amount] of the captured payment [gatewayRef]; returns the refund's reference. */
    fun refund(
        gatewayRef: String,
        amount: Money,
        account: GatewayAccount,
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
        account: GatewayAccount,
    ) = "demo_order_${UUID.randomUUID().toString().take(SHORT_ID)}"

    override fun refund(
        gatewayRef: String,
        amount: Money,
        account: GatewayAccount,
    ) = "demo_refund_${UUID.randomUUID().toString().take(SHORT_ID)}"

    private companion object {
        const val SHORT_ID = 12
    }
}
