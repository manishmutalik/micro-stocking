// A stockist's monthly pay as a pure function. Module: payments (module 7). Rule: PAY-05.

package com.microstock.payments.domain

import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/** The pay lines of design K6. */
enum class EarningsLine { RETAINER, ORDERS, ACCURACY_BONUS, STORAGE, GUARANTEE_TOP_UP }

/**
 * The Business settings behind stockist pay.
 *
 * @property retainer `stockist.retainerMonthly`
 * @property perOrder `stockist.perOrderPay`
 * @property bonusPerOrder `stockist.accuracyBonusPerOrder`
 * @property storagePerUnitMonth `stockist.storagePayPerUnitMonth`
 * @property firstMonthGuarantee `stockist.firstMonthGuarantee`
 * @property minAccuracy `quality.minStockAccuracyPct`
 * @property minOnTime `quality.minOnTimePackPct`
 * @property tds `tds.stockistCommissionPct`
 */
data class PayRates(
    val retainer: Money,
    val perOrder: Money,
    val bonusPerOrder: Money,
    val storagePerUnitMonth: Money,
    val firstMonthGuarantee: Money,
    val minAccuracy: BasisPoints,
    val minOnTime: BasisPoints,
    val tds: BasisPoints,
)

/**
 * What a stockist did in one month.
 *
 * @property approvedOn the day they were approved: their first month is that calendar month
 * @property active false while suspended (no retainer or guarantee then)
 * @property accuracyBps unit accuracy of that month's stock counts, or null without a count
 * @property onTimeBps on-time packing, or null when nothing was due
 * @property unitDays days each unit held at month end was stored, summed
 */
data class StockistMonth(
    val month: YearMonth,
    val approvedOn: LocalDate,
    val active: Boolean,
    val packedOrders: Int,
    val accuracyBps: Int?,
    val onTimeBps: Int?,
    val unitsStored: Int,
    val unitDays: Long,
)

/**
 * A month's pay. [lines] leaves out zero amounts.
 *
 * @property tds tax kept back from [gross], in whole rupees
 */
data class Earnings(
    val lines: Map<EarningsLine, Money>,
    val tds: Money,
) {
    /** Pay before tax. */
    val gross: Money get() = lines.values.sum()

    /** What reaches the stockist. */
    val net: Money get() = gross - tds
}

/** PAY-05. */
object StockistPay {
    /**
     * PAY-05: retainer + per-order pay + accuracy bonus (only when both quality thresholds are met that
     * month) + storage pay, topped up to the first-month guarantee, less TDS. In the month a stockist is
     * approved, the retainer and the guarantee cover the days from approval.
     */
    fun earnings(
        month: StockistMonth,
        rates: PayRates,
    ): Earnings {
        val days = activeDays(month)
        val dim = month.month.lengthOfMonth()
        val bonus = qualityMet(month.accuracyBps, month.onTimeBps, rates)
        val base =
            mapOf(
                EarningsLine.RETAINER to Proration.share(rates.retainer, days, dim),
                EarningsLine.ORDERS to rates.perOrder * month.packedOrders,
                EarningsLine.ACCURACY_BONUS to if (bonus) rates.bonusPerOrder * month.packedOrders else Money.ZERO,
                EarningsLine.STORAGE to Proration.share(rates.storagePerUnitMonth, month.unitDays, dim),
            )
        val guarantee = if (isFirstMonth(month)) Proration.share(rates.firstMonthGuarantee, days, dim) else Money.ZERO
        val topUp = maxOf(guarantee - base.values.sum(), Money.ZERO)
        val lines = (base + (EarningsLine.GUARANTEE_TOP_UP to topUp)).filterValues { !it.isZero }
        return Earnings(lines, wholeRupees(lines.values.sum().percentOf(rates.tds)))
    }

    /** Both quality thresholds are met; a month without a stock count can't show accuracy, so it earns no bonus. */
    fun qualityMet(
        accuracyBps: Int?,
        onTimeBps: Int?,
        rates: PayRates,
    ): Boolean =
        accuracyBps != null &&
            onTimeBps != null &&
            accuracyBps >= rates.minAccuracy.value &&
            onTimeBps >= rates.minOnTime.value

    /** Whether this is the calendar month the stockist was approved in. */
    fun isFirstMonth(month: StockistMonth): Boolean = YearMonth.from(month.approvedOn) == month.month

    private fun activeDays(month: StockistMonth): Long =
        when {
            !month.active -> 0
            isFirstMonth(month) -> (month.month.lengthOfMonth() - month.approvedOn.dayOfMonth + 1).toLong()
            else -> month.month.lengthOfMonth().toLong()
        }

    // Design K6: 2 % of ₹4,680 is shown as −₹94, the nearest rupee.
    private fun wholeRupees(amount: Money): Money =
        Money.ofRupees(BigDecimal.valueOf(amount.paise).divide(BigDecimal.valueOf(Money.PAISE_PER_RUPEE), 0, RoundingMode.HALF_UP).toLong())
}
