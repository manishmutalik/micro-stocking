// Brand billing as pure functions: statement weeks, plan fee periods, taxes and the statement's totals.
// Module: payments (module 7). Rules: PAY-02, PAY-03, PAY-04, CAT-05.

package com.microstock.payments.domain

import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** A statement week, Monday to Sunday (PAY-04). */
data class StatementWeek(
    val start: LocalDate,
) {
    init {
        require(start.dayOfWeek == DayOfWeek.MONDAY) { "A statement week starts on a Monday" }
    }

    /** The Sunday. */
    val end: LocalDate get() = start.plusDays(DAYS - 1)

    /** The week after. */
    fun next() = StatementWeek(start.plusDays(DAYS))

    /** The month that ends inside this week, if any: its storage is billed here (PAY-02). */
    val monthEnding: YearMonth?
        get() = YearMonth.from(start).takeIf { it.atEndOfMonth() <= end }

    /** E.g. `15–21 Dec 2026` or `28 Dec 2026 – 3 Jan 2027`. */
    val label: String
        get() =
            when {
                YearMonth.from(start) == YearMonth.from(end) -> "${start.dayOfMonth}–${end.format(FULL)}"
                start.year == end.year -> "${start.format(SHORT)} – ${end.format(FULL)}"
                else -> "${start.format(FULL)} – ${end.format(FULL)}"
            }

    /** The week containing a date. */
    companion object {
        private const val DAYS = 7L
        private val FULL = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        /** The week that contains [date]. */
        fun containing(date: LocalDate) = StatementWeek(date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
    }
}

/**
 * A plan a brand is on from [startsOn] (CAT-05).
 *
 * @property firstPaidDay PAY-03: the first day that is charged for
 */
data class PlanSubscription(
    val plan: String,
    val startsOn: LocalDate,
    val firstPaidDay: LocalDate,
)

/** One plan fee to bill: the days from [from] to the end of its month. */
data class PlanCharge(
    val plan: String,
    val from: LocalDate,
    val daysCharged: Int,
    val daysInMonth: Int,
) {
    /** The part of [monthlyFee] these days cost, to the nearest paisa. */
    fun amount(monthlyFee: Money): Money = Proration.share(monthlyFee, daysCharged.toLong(), daysInMonth)
}

/** Plan fees (PAY-03). */
object PlanBilling {
    /**
     * PAY-03: plan fees are billed monthly in advance, on the first of the month, or on the first paid day
     * for a brand that joins (or whose free month ends) mid-month, for the days left in that month.
     *
     * @return the charges that fall due within [week]
     */
    fun chargesDue(
        subscriptions: List<PlanSubscription>,
        week: StatementWeek,
    ): List<PlanCharge> =
        generateSequence(week.start) { it.plusDays(1) }
            .takeWhile { it <= week.end }
            .mapNotNull { day ->
                val subscription = planOn(subscriptions, day) ?: return@mapNotNull null
                val due = day == subscription.firstPaidDay || (day.dayOfMonth == 1 && day > subscription.firstPaidDay)
                if (!due) return@mapNotNull null
                PlanCharge(subscription.plan, day, day.lengthOfMonth() - day.dayOfMonth + 1, day.lengthOfMonth())
            }.toList()

    /** The subscription in force on [day], or null before the first. */
    fun planOn(
        subscriptions: List<PlanSubscription>,
        day: LocalDate,
    ): PlanSubscription? = subscriptions.filter { it.startsOn <= day }.maxByOrNull { it.startsOn }
}

/** Shares of a monthly amount by days. */
object Proration {
    /** [monthly] × [days] ÷ [daysInMonth], to the nearest paisa (half up). [days] may count unit-days. */
    fun share(
        monthly: Money,
        days: Long,
        daysInMonth: Int,
    ): Money =
        Money(
            (BigDecimal.valueOf(monthly.paise) * BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(daysInMonth.toLong()), 0, RoundingMode.HALF_UP)
                .longValueExact(),
        )
}

/**
 * The tax switches in force when a statement is cut. Nothing about GST is assumed in code: each part is off
 * until its setting is on.
 *
 * @property onFees `gst.onFeesPct`, null while undecided
 * @property collectedAtSource `gst.tcsPct` while `gst.ecommerceOperator` is ON, otherwise null
 */
data class TaxSettings(
    val onFees: BasisPoints?,
    val collectedAtSource: BasisPoints?,
)

/**
 * A statement's figures. Every amount is positive in the brand's favour.
 *
 * @property opening what earlier weeks left owing (zero or negative)
 */
data class StatementTotals(
    val opening: Money,
    val lines: Map<StatementLine, Money>,
) {
    /** Sales collected by the network (zero when the brand collects its own payments, PAY-07). */
    val collected: Money get() = group(StatementLine.Group.COLLECTED)

    /** Refunds charged to the brand, less refunds the network covers. */
    val refunds: Money get() = group(StatementLine.Group.REFUNDS)

    /** Fees (negative). */
    val fees: Money get() = group(StatementLine.Group.FEES)

    /** Taxes (negative). */
    val taxes: Money get() = group(StatementLine.Group.TAXES)

    /** PAY-04: sales collected − fees − refunds (− taxes), after what earlier weeks left owing. */
    val net: Money get() = opening + collected + refunds + fees + taxes

    /** GST the network adds to its own fees. */
    fun gstOnFees(rate: BasisPoints): Money = (-fees).percentOf(rate)

    /**
     * GST collected at source on the week's sales less refunds. Zero when the network collected nothing.
     * TODO(decision: GST operator): the law taxes the value before GST; products carry no GST rate yet, so
     * this uses the full amount collected. Add the rate per product before switching this on for real.
     */
    fun collectedAtSource(rate: BasisPoints): Money {
        val sales = collected + (lines[StatementLine.REFUNDS] ?: Money.ZERO)
        return if (sales.isNegative) Money.ZERO else sales.percentOf(rate)
    }

    private fun group(group: StatementLine.Group) = lines.filterKeys { it.group == group }.values.sum()
}

/** How a statement ends (PAY-04). */
enum class StatementStatus {
    /** The network will pay the brand on the due date. */
    SCHEDULED,

    /** The payout was sent. */
    PAID,

    /** The brand owes the invoice. */
    DUE,

    /** The brand paid the invoice. */
    RECEIVED,

    /** The brand owes a little and the network collects its sales, so it comes off the next payout. */
    CARRIED,

    /** Nothing owed either way. */
    NIL,
    ;

    /** Chooses the outcome of a statement. */
    companion object {
        /**
         * PAY-04: money in the brand's favour is paid out. Money the brand owes is invoiced, except when the
         * network collects the brand's sales: then the next payout covers it.
         */
        fun of(
            net: Money,
            networkCollects: Boolean,
        ): StatementStatus =
            when {
                net.isZero -> NIL
                !net.isNegative -> SCHEDULED
                networkCollects -> CARRIED
                else -> DUE
            }
    }
}

/** Numbers of fee invoices: `MS/26-27/000012`, at most the 16 characters GST invoices allow. */
object InvoiceNumbers {
    /** The Indian financial year (April to March) of [date], e.g. `26-27`. */
    fun financialYear(date: LocalDate): String {
        val start = if (date.monthValue >= FIRST_MONTH) date.year else date.year - 1
        return "%02d-%02d".format(start % CENTURY, (start + 1) % CENTURY)
    }

    /** The [sequence]-th invoice of [financialYear]. */
    fun format(
        financialYear: String,
        sequence: Int,
    ): String = "MS/$financialYear/%06d".format(sequence)

    private const val FIRST_MONTH = 4
    private const val CENTURY = 100
}
