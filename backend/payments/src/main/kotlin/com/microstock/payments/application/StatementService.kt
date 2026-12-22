// Cuts the weekly brand statements: books what the week still lacks (late events, plan fee, storage,
// taxes), then closes it as a payout or an invoice. Module: payments (module 7).
// Rules: PAY-02 (storage), PAY-03 (plan fee), PAY-04 (weekly statement), CAT-05.

package com.microstock.payments.application

import com.microstock.catalogue.api.BrandBillingFacts
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.inventory.api.InventoryApi
import com.microstock.payments.api.Collector
import com.microstock.payments.api.OrderBillingSource
import com.microstock.payments.api.PAYMENTS_MODULE
import com.microstock.payments.api.StatementIssued
import com.microstock.payments.domain.LedgerEntry
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.PlanBilling
import com.microstock.payments.domain.PlanSubscription
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.Proration
import com.microstock.payments.domain.StatementLine
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.domain.StatementTotals
import com.microstock.payments.domain.StatementWeek
import com.microstock.payments.domain.TaxSettings
import com.microstock.payments.infrastructure.JdbcBilling
import com.microstock.payments.infrastructure.JdbcMoneyLedger
import com.microstock.payments.infrastructure.StatementRow
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/** One brand's weekly statements. */
@Service
class StatementService(
    private val billing: JdbcBilling,
    private val ledger: JdbcMoneyLedger,
    private val books: MoneyBooks,
    private val charges: BrandCharges,
    private val catalogue: CatalogueApi,
    private val orders: OrderBillingSource,
    private val outbox: EventOutbox,
    private val calendar: CityCalendar,
    private val settings: SettingsService,
) {
    /**
     * PAY-04: closes the brand's next week that is over, in its own transaction. Safe to call again: a week
     * closes once.
     *
     * @return false when no finished week is left to close
     */
    @Transactional
    fun closeNextWeek(brandId: BrandId): Boolean {
        val brand = catalogue.billingFacts(brandId) ?: return false
        val verifiedOn = calendar.dateOf(brand.verifiedAt, brand.cityId)
        val firstWeek = StatementWeek.containing(verifiedOn)
        val billedThrough = billing.lockBilledThrough(brandId, brand.cityId, firstWeek.start.minusDays(1))
        val week = StatementWeek(billedThrough.plusDays(1))
        if (week.end >= calendar.today(brand.cityId)) return false

        bookMissingOrders(brand, week, isFirst = week == firstWeek)
        charges.bookPlanFees(brand, week)
        charges.bookStorage(brand, week)
        val totals = charges.bookTaxes(brand, week, totals(brandId, week))
        issue(brand, week, totals)
        billing.setBilledThrough(brandId, week.end)
        return true
    }

    /** CAT-05: records a plan change from [startsOn], after the plan the brand had. */
    @Transactional
    fun planChanged(
        brandId: BrandId,
        fromPlan: String,
        toPlan: String,
        startsOn: LocalDate,
    ) {
        val brand = catalogue.billingFacts(brandId) ?: return
        charges.subscriptions(brand, fromPlan)
        billing.saveSubscription(brandId, brand.cityId, PlanSubscription(toPlan, startsOn, startsOn))
    }

    // An order whose event hasn't arrived yet, or that was delivered before the ledger existed, still counts.
    private fun bookMissingOrders(
        brand: BrandBillingFacts,
        week: StatementWeek,
        isFirst: Boolean,
    ) {
        val from = if (isFirst) Instant.EPOCH else calendar.startOf(week.start.minusDays(LOOK_BACK_DAYS), brand.cityId)
        orders
            .deliveredOrders(brand.id, from, calendar.startOf(week.end.plusDays(1), brand.cityId))
            .filterNot { books.isDelivered(it.orderId) }
            .forEach(books::delivered)
    }

    private fun totals(
        brandId: BrandId,
        week: StatementWeek,
    ) = StatementTotals(ledger.brandBalanceBefore(brandId, week.start), ledger.brandLines(brandId, week.start, week.end))

    private fun issue(
        brand: BrandBillingFacts,
        week: StatementWeek,
        totals: StatementTotals,
    ) {
        val networkCollects = charges.networkCollects(brand, week.end)
        val status = StatementStatus.of(totals.net, networkCollects)
        // A quiet week has no statement; a debt carried from before waits for the next one.
        if (totals.lines.isEmpty() && status in setOf(StatementStatus.NIL, StatementStatus.CARRIED)) return
        val statement =
            StatementRow(
                UUID.randomUUID(),
                brand.cityId,
                brand.id,
                charges.planOn(brand, week.end),
                week,
                ledger.ordersBilled(brand.id, week.start, week.end),
                totals,
                status,
                week.end.plusDays(settings.number(SettingKey.BILLING_PAYOUT_DELAY_DAYS, brand.cityId).toLong()),
                calendar.now(),
            )
        billing.insert(statement)
        if (totals.fees.isNegative) {
            val gst = -(totals.lines[StatementLine.GST_ON_FEES] ?: Money.ZERO)
            billing.insertInvoice(statement, -totals.fees, gst, calendar.today(brand.cityId))
        }
        if (status != StatementStatus.SCHEDULED && status != StatementStatus.DUE) return
        ledger.post(
            LedgerTransaction(
                brand.cityId,
                "STATEMENT_CLOSED",
                statement.id,
                week.end,
                "Statement ${week.label}",
                Postings.statementClosed(totals.net),
                brand.id,
            ),
        )
        val amount = if (totals.net.isNegative) -totals.net else totals.net
        outbox.append(PAYMENTS_MODULE, StatementIssued(brand.id, week.label, amount.paise, brand.cityId))
    }

    private companion object {
        /** How far back a closing week still looks for orders the ledger lacks. */
        const val LOOK_BACK_DAYS = 31L
    }
}

/** The charges of a brand that don't come from an order: plan fee, storage and taxes. */
@Service
class BrandCharges(
    private val billing: JdbcBilling,
    private val ledger: JdbcMoneyLedger,
    private val inventory: InventoryApi,
    private val calendar: CityCalendar,
    private val settings: SettingsService,
) {
    /**
     * The brand's plan history, started from its verification the first time.
     *
     * PAY-03: a Storefront brand's first month is free; Fulfil is charged from the first day.
     */
    fun subscriptions(
        brand: BrandBillingFacts,
        firstPlan: String = brand.plan.name,
    ): List<PlanSubscription> {
        val known = billing.subscriptions(brand.id)
        if (known.isNotEmpty()) return known
        val verifiedOn = calendar.dateOf(brand.verifiedAt, brand.cityId)
        val firstPaid = if (firstPlan == BrandPlan.STOREFRONT.name) verifiedOn.plusMonths(1) else verifiedOn
        billing.saveSubscription(brand.id, brand.cityId, PlanSubscription(firstPlan, verifiedOn, firstPaid))
        return billing.subscriptions(brand.id)
    }

    /** The plan in force on [day]. */
    fun planOn(
        brand: BrandBillingFacts,
        day: LocalDate,
    ): String = PlanBilling.planOn(subscriptions(brand), day)?.plan ?: brand.plan.name

    /** PAY-07: whether the network collects this brand's sales, so what it owes can come off the next payout. */
    fun networkCollects(
        brand: BrandBillingFacts,
        day: LocalDate,
    ): Boolean =
        planOn(brand, day) == BrandPlan.STOREFRONT.name &&
            settings.choice(SettingKey.PAYMENTS_STOREFRONT_COLLECTOR, brand.cityId) == Collector.NETWORK.name

    /** The monthly fee of [plan]. */
    fun monthlyFee(
        plan: String,
        cityId: CityId,
    ): Money =
        settings.money(
            if (plan == BrandPlan.STOREFRONT.name) SettingKey.PLAN_STOREFRONT_MONTHLY_FEE else SettingKey.PLAN_FULFIL_MONTHLY_FEE,
            cityId,
        )

    /** PAY-03: the plan fees that fall due in [week]. A suspended brand isn't charged. */
    fun bookPlanFees(
        brand: BrandBillingFacts,
        week: StatementWeek,
    ) {
        val subscriptions = subscriptions(brand)
        if (brand.status == BrandStatus.SUSPENDED) return
        PlanBilling.chargesDue(subscriptions, week).forEach { charge ->
            val fee = Postings.charge(StatementLine.PLAN_FEE, charge.amount(monthlyFee(charge.plan, brand.cityId)))
            book(brand, "PLAN_FEE", charge.from, "Monthly plan from ${charge.from}", fee)
        }
    }

    /** PAY-02: storage of the month that ends in [week], per unit held at month end, by day count. */
    fun bookStorage(
        brand: BrandBillingFacts,
        week: StatementWeek,
    ) {
        val month = week.monthEnding ?: return
        val storage = storageFee(brand, month, month.plusMonths(1).atDay(1))
        book(brand, "STORAGE", month.atEndOfMonth(), "Storage $month", Postings.charge(StatementLine.STORAGE, storage))
    }

    /** The storage fee of [month] for stock held up to [until] (exclusive). */
    private fun storageFee(
        brand: BrandBillingFacts,
        month: YearMonth,
        until: LocalDate,
    ): Money {
        val unitDays = inventory.storageHeld(brand.cityId, month.atDay(1), until).filter { it.brandId == brand.id }.sumOf { it.unitDays }
        return Proration.share(settings.money(SettingKey.FEES_STORAGE_PER_UNIT_MONTH, brand.cityId), unitDays, month.lengthOfMonth())
    }

    /** Books the taxes whose switches are on, and returns the week's [totals] with them. */
    fun bookTaxes(
        brand: BrandBillingFacts,
        week: StatementWeek,
        totals: StatementTotals,
    ): StatementTotals {
        val tax = taxSettings(brand.cityId)
        val amounts =
            mapOf(
                StatementLine.GST_ON_FEES to (tax.onFees?.let(totals::gstOnFees) ?: Money.ZERO),
                StatementLine.GST_TCS to (tax.collectedAtSource?.let(totals::collectedAtSource) ?: Money.ZERO),
            ).filterValues { !it.isZero }
        amounts.forEach { (line, amount) ->
            book(brand, line.name, week.end, "${line.label}, ${week.label}", Postings.charge(line, amount))
        }
        return totals.copy(lines = totals.lines + amounts.mapValues { -it.value })
    }

    // TODO(decision: GST operator): off until the accountant confirms; both parts are Business settings.
    private fun taxSettings(cityId: CityId) =
        TaxSettings(
            settings.percentOrNull(SettingKey.GST_ON_FEES_PCT, cityId),
            if (settings.choice(SettingKey.GST_ECOMMERCE_OPERATOR, cityId) == "ON") {
                settings.percent(SettingKey.GST_TCS_PCT, cityId)
            } else {
                null
            },
        )

    // One charge of a kind per brand and day, so closing a week again can't charge twice.
    private fun book(
        brand: BrandBillingFacts,
        kind: String,
        date: LocalDate,
        note: String,
        entries: List<LedgerEntry>,
    ) {
        val reference = UUID.nameUUIDFromBytes("$kind:${brand.id.value}:$date".toByteArray())
        ledger.post(LedgerTransaction(brand.cityId, kind, reference, date, note, entries, brand.id))
    }
}
