// The double-entry money ledger: accounts, balanced transactions and the entries of every kind of money
// movement, as pure functions. Module: payments (module 7).
// Rules: PAY-01 (balanced, never edited), PAY-02 (brand fees), PAY-04, PAY-05, PAY-07.

package com.microstock.payments.domain

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import java.time.LocalDate
import java.util.UUID

/** The network's accounts. Tax has its own accounts, so tax money is never mixed with income. */
enum class Account {
    /** Customer money held in the network's payment gateway account. */
    GATEWAY,

    /** Money sent to and received from brands and stockists. */
    BANK,

    /** Customer payments for orders not delivered yet. */
    CUSTOMER_DEPOSITS,

    /** What the network owes each brand in the open week (a debit balance is owed by the brand). */
    BRAND_BALANCE,

    /** Statement payouts scheduled and not sent yet. */
    BRAND_PAYOUTS_DUE,

    /** Invoiced fees brands haven't paid yet. */
    BRAND_RECEIVABLE,

    COMMISSION_INCOME,
    ORDER_FEE_INCOME,
    DELIVERY_FEE_INCOME,
    STORAGE_INCOME,
    PLAN_FEE_INCOME,

    /** Refunds the network bears, such as a late delivery (ORD-07). */
    REFUND_COST,

    STOCKIST_BALANCE,
    STOCKIST_PAY_COST,

    /** GST on the network's own fees, owed to the government. */
    GST_ON_FEES,

    /** GST collected at source as an e-commerce operator, owed to the government. */
    GST_TCS,

    /** Income tax deducted from stockist pay, owed to the government (PAY-05). */
    TDS_PAYABLE,
}

/** The lines a brand statement can show (PAY-04). [label] is the plain-language wording of design B6. */
enum class StatementLine(
    val label: String,
    val group: Group,
) {
    SALES("Customer payments for products", Group.COLLECTED),
    CUSTOMER_DELIVERY("Delivery fees customers paid", Group.COLLECTED),
    REFUNDS("Refunds to customers", Group.REFUNDS),
    REFUNDS_COVERED("Refunds we cover", Group.REFUNDS),
    COMMISSION("Commission", Group.FEES),
    ORDER_FEE("Pick and pack fee", Group.FEES),
    DELIVERY_FEE("Same-day delivery", Group.FEES),
    STORAGE("Storage", Group.FEES),
    PLAN_FEE("Monthly plan", Group.FEES),
    GST_ON_FEES("GST on our fees", Group.TAXES),
    GST_TCS("GST collected at source", Group.TAXES),

    /** The statement's own payout or invoice; never shown as a line. */
    SETTLEMENT("Settled", Group.SETTLEMENT),
    ;

    /** Which statement column a line adds to. */
    enum class Group { COLLECTED, REFUNDS, FEES, TAXES, SETTLEMENT }
}

/**
 * One side of a transaction.
 *
 * @property debit positive for a debit, negative for a credit; never zero
 * @property line the statement or earnings line it shows as, on brand and stockist balances
 */
data class LedgerEntry(
    val account: Account,
    val debit: Money,
    val line: String? = null,
)

/**
 * One movement of money.
 *
 * PAY-01: it can only be built balanced.
 *
 * @property kind with [referenceId] identifies the movement, so it is never booked twice
 * @throws IllegalArgumentException if the entries don't sum to zero
 */
data class LedgerTransaction(
    val cityId: CityId,
    val kind: String,
    val referenceId: UUID,
    val date: LocalDate,
    val note: String,
    val entries: List<LedgerEntry>,
    val brandId: BrandId? = null,
    val stockistId: StockistId? = null,
    val orderId: OrderId? = null,
) {
    init {
        require(entries.none { it.debit.isZero }) { "A ledger entry can't be zero" }
        require(entries.map { it.debit }.sum().isZero) { "PAY-01: $kind does not balance" }
    }
}

/** The fees of one order (PAY-02). */
data class OrderFees(
    val commission: Money,
    val orderFee: Money,
    val delivery: Money,
)

/**
 * The entries of each money movement. A zero amount simply leaves its entries out; an empty list means
 * there is nothing to book.
 */
object Postings {
    /** PAY-07: the network's gateway account received a customer payment. */
    fun captured(amount: Money) = move(Account.GATEWAY, Account.CUSTOMER_DEPOSITS, amount)

    /**
     * A refund from the network's gateway account. A refund charged to the brand comes out of the order's
     * deposit before delivery, and out of the brand's balance after it.
     */
    fun refundedByNetwork(
        amount: Money,
        chargedToBrand: Boolean,
        delivered: Boolean,
    ): List<LedgerEntry> =
        when {
            !chargedToBrand -> move(Account.REFUND_COST, Account.GATEWAY, amount)
            delivered -> move(Account.BRAND_BALANCE, Account.GATEWAY, amount, debitLine = StatementLine.REFUNDS)
            else -> move(Account.CUSTOMER_DEPOSITS, Account.GATEWAY, amount)
        }

    /** PAY-07: the brand's own gateway account paid a refund the network bears, so the network owes it back. */
    fun refundCoveredForBrand(amount: Money) =
        move(Account.REFUND_COST, Account.BRAND_BALANCE, amount, creditLine = StatementLine.REFUNDS_COVERED)

    /** A cancelled order was refunded in full: what an earlier network-borne refund left in the deposit returns to the network. */
    fun depositReleased(amount: Money) = move(Account.CUSTOMER_DEPOSITS, Account.REFUND_COST, amount)

    /**
     * PAY-04: the sale of a delivered order becomes the brand's money.
     *
     * @param held what is left of the customer's payment; anything less than the sale was refunded before delivery
     */
    fun sale(
        items: Money,
        customerDelivery: Money,
        held: Money,
    ): List<LedgerEntry> =
        listOf(
            LedgerEntry(Account.CUSTOMER_DEPOSITS, held),
            LedgerEntry(Account.BRAND_BALANCE, items + customerDelivery - held, StatementLine.REFUNDS.name),
            LedgerEntry(Account.BRAND_BALANCE, -items, StatementLine.SALES.name),
            LedgerEntry(Account.BRAND_BALANCE, -customerDelivery, StatementLine.CUSTOMER_DELIVERY.name),
        ).filterNot { it.debit.isZero }

    /** PAY-02: commission plus pick or fulfilment fee plus delivery fee. */
    fun orderFees(fees: OrderFees): List<LedgerEntry> =
        charge(StatementLine.COMMISSION, fees.commission) +
            charge(StatementLine.ORDER_FEE, fees.orderFee) +
            charge(StatementLine.DELIVERY_FEE, fees.delivery)

    /** Charges a brand one fee or tax line. */
    fun charge(
        line: StatementLine,
        amount: Money,
    ): List<LedgerEntry> = move(Account.BRAND_BALANCE, accountOf(line), amount, debitLine = line)

    /** PAY-04: a statement closes with [net]: a payout to schedule (positive) or an invoice (negative). */
    fun statementClosed(net: Money): List<LedgerEntry> =
        if (net.isNegative) {
            move(Account.BRAND_RECEIVABLE, Account.BRAND_BALANCE, -net, creditLine = StatementLine.SETTLEMENT)
        } else {
            move(Account.BRAND_BALANCE, Account.BRAND_PAYOUTS_DUE, net, debitLine = StatementLine.SETTLEMENT)
        }

    /** A scheduled statement payout was sent. */
    fun brandPaid(amount: Money) = move(Account.BRAND_PAYOUTS_DUE, Account.BANK, amount)

    /** A brand paid its invoice. */
    fun invoiceReceived(amount: Money) = move(Account.BANK, Account.BRAND_RECEIVABLE, amount)

    /** PAY-05: a stockist's month was finalised: each pay line, then the tax kept back. */
    fun stockistEarned(earnings: Earnings): List<LedgerEntry> =
        earnings.lines.flatMap { (line, amount) ->
            listOf(LedgerEntry(Account.STOCKIST_PAY_COST, amount, line.name), LedgerEntry(Account.STOCKIST_BALANCE, -amount, line.name))
        } +
            listOf(
                LedgerEntry(Account.STOCKIST_BALANCE, earnings.tds, TDS_LINE),
                LedgerEntry(Account.TDS_PAYABLE, -earnings.tds),
            ).filterNot { it.debit.isZero }

    /** PAY-05: a stockist was paid. */
    fun stockistPaid(amount: Money) = listOf(LedgerEntry(Account.STOCKIST_BALANCE, amount, "PAYOUT"), LedgerEntry(Account.BANK, -amount))

    private fun accountOf(line: StatementLine): Account =
        when (line) {
            StatementLine.COMMISSION -> Account.COMMISSION_INCOME
            StatementLine.ORDER_FEE -> Account.ORDER_FEE_INCOME
            StatementLine.DELIVERY_FEE -> Account.DELIVERY_FEE_INCOME
            StatementLine.STORAGE -> Account.STORAGE_INCOME
            StatementLine.PLAN_FEE -> Account.PLAN_FEE_INCOME
            StatementLine.GST_ON_FEES -> Account.GST_ON_FEES
            StatementLine.GST_TCS -> Account.GST_TCS
            else -> error("$line is not a charge")
        }

    private fun move(
        debit: Account,
        credit: Account,
        amount: Money,
        debitLine: StatementLine? = null,
        creditLine: StatementLine? = null,
    ): List<LedgerEntry> =
        if (amount.isZero) {
            emptyList()
        } else {
            listOf(LedgerEntry(debit, amount, debitLine?.name), LedgerEntry(credit, -amount, creditLine?.name))
        }

    private const val TDS_LINE = "TDS"
}
