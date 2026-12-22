// Unit and property tests for the money ledger's entries. Rules: PAY-01, PAY-02, PAY-04, PAY-07.

package com.microstock.payments

import com.microstock.payments.domain.Account
import com.microstock.payments.domain.LedgerEntry
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.OrderFees
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.StatementLine
import com.microstock.payments.domain.StatementTotals
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import net.jqwik.api.ForAll
import net.jqwik.api.Property
import net.jqwik.api.constraints.IntRange
import net.jqwik.api.constraints.LongRange
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class LedgerTest {
    private fun transaction(entries: List<LedgerEntry>) =
        LedgerTransaction(CityId.new(), "TEST", UUID.randomUUID(), LocalDate.of(2026, 11, 4), "test", entries)

    private fun rupees(amount: Long) = Money.ofRupees(amount)

    private fun balance(
        entries: List<LedgerEntry>,
        account: Account,
    ): Money = entries.filter { it.account == account }.map { it.debit }.sum()

    /** The brand's statement lines, in its favour. */
    private fun totals(entries: List<LedgerEntry>) =
        StatementTotals(
            Money.ZERO,
            entries
                .filter { it.account == Account.BRAND_BALANCE }
                .groupBy { StatementLine.valueOf(requireNotNull(it.line)) }
                .mapValues { (_, lines) -> -lines.map { it.debit }.sum() },
        )

    @Test
    fun `a transaction that doesn't balance can't be built (PAY-01)`() {
        assertThatThrownBy {
            transaction(listOf(LedgerEntry(Account.GATEWAY, rupees(100)), LedgerEntry(Account.CUSTOMER_DEPOSITS, -rupees(99))))
        }.hasMessageContaining("PAY-01")
    }

    @Test
    fun `a refund before delivery lowers the brand's sale, one we cover doesn't (PAY-04)`() {
        val paid = Postings.captured(rupees(634))
        val charged = Postings.refundedByNetwork(rupees(100), chargedToBrand = true, delivered = false)
        val covered = Postings.refundedByNetwork(rupees(59), chargedToBrand = false, delivered = false)
        val held = -balance(paid + charged + covered, Account.CUSTOMER_DEPOSITS)
        val all = paid + charged + covered + Postings.sale(rupees(575), rupees(59), held)

        val totals = totals(all)
        assertThat(totals.collected).isEqualTo(rupees(634))
        assertThat(totals.refunds).isEqualTo(-rupees(100))
        assertThat(balance(all, Account.REFUND_COST)).isEqualTo(rupees(59))
        assertThat(balance(all, Account.CUSTOMER_DEPOSITS)).isEqualTo(Money.ZERO)
    }

    @Test
    fun `when the brand collects its own payments, a refund we cover is owed back to it (PAY-07)`() {
        assertThat(totals(Postings.refundCoveredForBrand(rupees(59))).net).isEqualTo(rupees(59))
    }

    // One order through any mix of amounts and refunds, before and after delivery: every movement balances
    // (PAY-01), nothing stays in deposits, and the brand's net is sales − fees − refunds charged to it (PAY-04).
    @Property(tries = 500)
    fun `money always balances and the brand gets sales minus fees minus its refunds (PAY-01, PAY-04)`(
        @ForAll @LongRange(min = 1, max = 5_000_00) itemsPaise: Long,
        @ForAll @LongRange(min = 0, max = 118_00) deliveryPaise: Long,
        @ForAll @IntRange(min = 0, max = 2_500) commissionBps: Int,
        @ForAll refundsChargedToBrand: List<Boolean>,
        @ForAll @IntRange(min = 0, max = 5) refundsBeforeDelivery: Int,
    ) {
        val items = Money(itemsPaise)
        val delivery = Money(deliveryPaise)
        val refund = Money((items + delivery).paise / (refundsChargedToBrand.size + 1))
        val fees = OrderFees(items.percentOf(BasisPoints(commissionBps)), rupees(15), rupees(59))

        fun refunds(
            list: List<Boolean>,
            delivered: Boolean,
        ) = list.flatMap { Postings.refundedByNetwork(refund, chargedToBrand = it, delivered = delivered) }

        val before = Postings.captured(items + delivery) + refunds(refundsChargedToBrand.take(refundsBeforeDelivery), delivered = false)
        val held = -balance(before, Account.CUSTOMER_DEPOSITS)
        val after = refunds(refundsChargedToBrand.drop(refundsBeforeDelivery), delivered = true)
        val all = before + Postings.sale(items, delivery, held) + Postings.orderFees(fees) + after

        assertThat(all.map { it.debit }.sum()).isEqualTo(Money.ZERO)
        assertThat(balance(all, Account.CUSTOMER_DEPOSITS)).isEqualTo(Money.ZERO)
        val charged = refund * refundsChargedToBrand.count { it }
        assertThat(totals(all).net).isEqualTo(items + delivery - charged - fees.commission - fees.orderFee - fees.delivery)

        val closed = all + Postings.statementClosed(totals(all).net)
        assertThat(balance(closed, Account.BRAND_BALANCE)).isEqualTo(Money.ZERO)
        assertThat(closed.map { it.debit }.sum()).isEqualTo(Money.ZERO)
    }
}
