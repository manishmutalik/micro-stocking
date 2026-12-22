// The port that sends money to brands and stockists, and the demo version used until a real payouts
// account is connected. Module: payments (module 7). Rules: PAY-04, PAY-05.

package com.microstock.payments.application

import com.microstock.shared.api.money.Money
import java.util.UUID

/** Who gets a payout. */
data class PayoutTo(
    val kind: String,
    val id: UUID,
    val name: String,
)

/** What the bank side answered: a reference, or why it failed. */
sealed interface PayoutResult {
    /** The money is on its way. */
    data class Sent(
        val reference: String,
    ) : PayoutResult

    /** Nothing was sent; the next payout run tries again. */
    data class Failed(
        val reason: String,
    ) : PayoutResult
}

/** Sends payouts (RazorpayX or a bank in production). */
interface PayoutGateway {
    /** Stored name, e.g. `DEMO`. */
    val name: String

    /**
     * Sends [amount] to [to].
     *
     * @param key the same for every attempt at one payout, so a retry can never pay twice
     */
    fun send(
        to: PayoutTo,
        amount: Money,
        key: UUID,
    ): PayoutResult
}

/**
 * Accepts every payout and moves no money. TODO(go-live): a real implementation, which also needs
 * stockists' bank details (not collected yet, see docs/open-decisions.md).
 */
class DemoPayoutGateway : PayoutGateway {
    override val name = "DEMO"

    override fun send(
        to: PayoutTo,
        amount: Money,
        key: UUID,
    ): PayoutResult = PayoutResult.Sent("demo_payout_${key.toString().take(SHORT_ID)}")

    private companion object {
        const val SHORT_ID = 8
    }
}
