// A stockist's monthly earnings: a live estimate until the month is paid, frozen after. Module: payments
// (module 7). Rules: PAY-05, RPT-01 (frozen by the payout run), IDN-03. Design K6.

package com.microstock.payments.application

import com.microstock.dispatch.api.DispatchApi
import com.microstock.identity.api.IdentityApi
import com.microstock.identity.api.StockistPayee
import com.microstock.identity.api.StockistStatus
import com.microstock.inventory.api.InventoryApi
import com.microstock.payments.domain.Earnings
import com.microstock.payments.domain.PayRates
import com.microstock.payments.domain.StockistMonth
import com.microstock.payments.domain.StockistPay
import com.microstock.payments.infrastructure.EarningsRow
import com.microstock.payments.infrastructure.JdbcPayouts
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.YearMonth
import java.util.UUID

/** One line of a month's pay. */
data class EarningsLineView(
    val line: String,
    val amountPaise: Long,
)

/**
 * A stockist's month as the stockist app and ops see it.
 *
 * @property status `ESTIMATE` (not paid yet), `FINAL` (frozen, payout not sent) or `PAID`
 * @property accuracyBps null when no stock count was submitted that month
 * @property onTimeBps null when no order was due
 * @property firstMonth the first month the stockist was active, as `YYYY-MM`
 */
data class EarningsView(
    val stockistId: StockistId,
    val stockistName: String,
    val month: String,
    val firstMonth: String,
    val status: String,
    val packedOrders: Int,
    val accuracyBps: Int?,
    val onTimeBps: Int?,
    val minAccuracyBps: Int,
    val minOnTimeBps: Int,
    val bonusEarned: Boolean,
    val bonusPerOrderPaise: Long,
    val perOrderPaise: Long,
    val storagePerUnitPaise: Long,
    val unitsStored: Int,
    val lines: List<EarningsLineView>,
    val grossPaise: Long,
    val tdsBps: Int,
    val tdsPaise: Long,
    val netPaise: Long,
    val paidAt: Instant?,
)

/** Calculates and freezes stockist pay. */
@Service
class EarningsService(
    private val identity: IdentityApi,
    private val dispatch: DispatchApi,
    private val inventory: InventoryApi,
    private val payouts: JdbcPayouts,
    private val settings: SettingsService,
    private val calendar: CityCalendar,
) {
    /**
     * The earnings of [month] (`null` for the current month), for the stockist themselves or ops.
     *
     * @throws DomainException with FORBIDDEN for anyone else
     */
    @Transactional(readOnly = true)
    fun view(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        month: YearMonth?,
    ): EarningsView {
        if (!caller.canAccessStockist(stockistId)) throw DomainException(ErrorCode.FORBIDDEN, "You can only see your own earnings.")
        val payee = identity.stockistPayee(stockistId) ?: throw NotFoundException("Stockist", stockistId)
        val current = YearMonth.from(calendar.today(payee.cityId))
        return view(payee, minOf(month ?: current, current), null)
    }

    /** Every payable stockist's [month], by name. */
    @Transactional(readOnly = true)
    fun forCity(
        cityId: CityId,
        month: YearMonth,
    ): List<EarningsView> {
        val storage = storageByStockist(cityId, month)
        return payeesIn(cityId, month).map { view(it, month, storage) }
    }

    /** Stockists who were approved by the end of [month]. */
    fun payeesIn(
        cityId: CityId,
        month: YearMonth,
    ): List<StockistPayee> = identity.payableStockists(cityId).filter { firstMonth(it) <= month }

    /** RPT-01: the frozen earnings of a finished month, calculated and stored now if they weren't yet. */
    fun freeze(
        payee: StockistPayee,
        month: YearMonth,
    ): EarningsRow {
        payouts.earnings(payee.id, month)?.let { return it }
        return calculate(payee, month, null).also(payouts::insertEarnings)
    }

    private fun view(
        payee: StockistPayee,
        month: YearMonth,
        storage: Map<StockistId, Storage>?,
    ): EarningsView {
        if (month < firstMonth(payee)) throw NotFoundException("Earnings for month", month)
        val frozen = payouts.earnings(payee.id, month)
        val row = frozen ?: calculate(payee, month, storage)
        val paid = frozen?.let { payouts.payoutFor(it.id) }?.takeIf { it.sent }
        val rates = rates(row.appliedSettings)
        return EarningsView(
            stockistId = payee.id,
            stockistName = payee.displayName,
            month = month.toString(),
            firstMonth = firstMonth(payee).toString(),
            status =
                if (frozen == null) {
                    "ESTIMATE"
                } else if (paid == null) {
                    "FINAL"
                } else {
                    "PAID"
                },
            packedOrders = row.packedOrders,
            accuracyBps = row.accuracyBps,
            onTimeBps = row.onTimeBps,
            minAccuracyBps = rates.minAccuracy.value,
            minOnTimeBps = rates.minOnTime.value,
            bonusEarned = StockistPay.qualityMet(row.accuracyBps, row.onTimeBps, rates),
            bonusPerOrderPaise = rates.bonusPerOrder.paise,
            perOrderPaise = rates.perOrder.paise,
            storagePerUnitPaise = rates.storagePerUnitMonth.paise,
            unitsStored = row.unitsStored,
            lines =
                row.earnings.lines.entries
                    .sortedBy { it.key }
                    .map { (line, amount) -> EarningsLineView(line.name, amount.paise) },
            grossPaise = row.earnings.gross.paise,
            tdsBps = rates.tds.value,
            tdsPaise = row.earnings.tds.paise,
            netPaise = row.earnings.net.paise,
            paidAt = paid?.updatedAt,
        )
    }

    private fun calculate(
        payee: StockistPayee,
        month: YearMonth,
        storage: Map<StockistId, Storage>?,
    ): EarningsRow {
        val from = calendar.startOf(month.atDay(1), payee.cityId)
        val until = calendar.startOf(month.plusMonths(1).atDay(1), payee.cityId)
        val packing = dispatch.packingRecord(payee.id, from, until)
        val held = (storage ?: storageByStockist(payee.cityId, month))[payee.id] ?: Storage(0, 0)
        val applied = settings.snapshot(RATE_KEYS, payee.cityId)
        val facts =
            StockistMonth(
                month,
                calendar.dateOf(payee.approvedAt, payee.cityId),
                payee.status == StockistStatus.APPROVED,
                packing.packed,
                inventory.countAccuracyBps(payee.id, from, until),
                packing.onTimeBps,
                held.units,
                held.unitDays,
            )
        val earnings: Earnings = StockistPay.earnings(facts, rates(applied))
        return EarningsRow(
            UUID.randomUUID(),
            payee.cityId,
            payee.id,
            month,
            facts.packedOrders,
            facts.accuracyBps,
            facts.onTimeBps,
            facts.unitsStored,
            earnings,
            applied,
            calendar.now(),
        )
    }

    private data class Storage(
        val units: Int,
        val unitDays: Long,
    )

    // A running month counts the days up to today.
    private fun storageByStockist(
        cityId: CityId,
        month: YearMonth,
    ): Map<StockistId, Storage> {
        val until = minOf(month.plusMonths(1).atDay(1), calendar.today(cityId).plusDays(1))
        return inventory
            .storageHeld(cityId, month.atDay(1), until)
            .groupBy { it.stockistId }
            .mapValues { (_, held) -> Storage(held.sumOf { it.unitsAtEnd }, held.sumOf { it.unitDays }) }
    }

    private fun firstMonth(payee: StockistPayee): YearMonth = YearMonth.from(calendar.dateOf(payee.approvedAt, payee.cityId))

    private fun rates(applied: Map<String, String?>): PayRates {
        fun value(key: SettingKey): Long = requireNotNull(applied[key.key]) { "Business setting '${key.key}' has no value" }.toLong()

        fun money(key: SettingKey) = Money(value(key))

        fun percent(key: SettingKey) = BasisPoints(value(key).toInt())
        return PayRates(
            retainer = money(SettingKey.STOCKIST_RETAINER_MONTHLY),
            perOrder = money(SettingKey.STOCKIST_PER_ORDER_PAY),
            bonusPerOrder = money(SettingKey.STOCKIST_ACCURACY_BONUS_PER_ORDER),
            storagePerUnitMonth = money(SettingKey.STOCKIST_STORAGE_PAY_PER_UNIT_MONTH),
            firstMonthGuarantee = money(SettingKey.STOCKIST_FIRST_MONTH_GUARANTEE),
            minAccuracy = percent(SettingKey.QUALITY_MIN_STOCK_ACCURACY_PCT),
            minOnTime = percent(SettingKey.QUALITY_MIN_ON_TIME_PACK_PCT),
            tds = percent(SettingKey.TDS_STOCKIST_COMMISSION_PCT),
        )
    }

    private companion object {
        /** The settings behind stockist pay, stored with each frozen month. */
        val RATE_KEYS =
            listOf(
                SettingKey.STOCKIST_RETAINER_MONTHLY,
                SettingKey.STOCKIST_PER_ORDER_PAY,
                SettingKey.STOCKIST_ACCURACY_BONUS_PER_ORDER,
                SettingKey.STOCKIST_STORAGE_PAY_PER_UNIT_MONTH,
                SettingKey.STOCKIST_FIRST_MONTH_GUARANTEE,
                SettingKey.QUALITY_MIN_STOCK_ACCURACY_PCT,
                SettingKey.QUALITY_MIN_ON_TIME_PACK_PCT,
                SettingKey.TDS_STOCKIST_COMMISSION_PCT,
            )
    }
}
