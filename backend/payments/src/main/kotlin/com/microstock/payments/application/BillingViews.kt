// What the brand portal's Billing page and the printable statement show. Module: payments (module 7).
// Rules: IDN-03, PAY-03, PAY-04, PAY-07, CAT-05. Design B6.

package com.microstock.payments.application

import com.microstock.catalogue.api.BrandBillingFacts
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.payments.domain.PlanBilling
import com.microstock.payments.domain.PlanSubscription
import com.microstock.payments.domain.StatementLine
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.domain.StatementTotals
import com.microstock.payments.domain.StatementWeek
import com.microstock.payments.infrastructure.InvoiceRow
import com.microstock.payments.infrastructure.JdbcBilling
import com.microstock.payments.infrastructure.JdbcMoneyLedger
import com.microstock.payments.infrastructure.StatementRow
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * One line of a statement.
 *
 * @property group the column it adds to: `COLLECTED`, `REFUNDS`, `FEES` or `TAXES`
 * @property amountPaise positive in the brand's favour
 */
data class StatementLineView(
    val line: String,
    val label: String,
    val group: String,
    val amountPaise: Long,
)

/** The invoice for a statement's fees. */
data class InvoiceView(
    val number: String,
    val feesPaise: Long,
    val gstPaise: Long,
    val totalPaise: Long,
    val issuedOn: LocalDate,
)

/**
 * A weekly statement. Money columns are positive in the brand's favour, so fees are negative.
 *
 * @property status `OPEN` for the running week, otherwise a statement status such as `SCHEDULED` or `DUE`
 * @property netPaise positive: the network pays the brand; negative: the brand owes it
 */
data class StatementView(
    val id: UUID?,
    val brandId: BrandId,
    val brandName: String,
    val period: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val plan: BrandPlan,
    val orderCount: Int,
    val openingPaise: Long,
    val collectedPaise: Long,
    val refundsPaise: Long,
    val feesPaise: Long,
    val taxesPaise: Long,
    val netPaise: Long,
    val lines: List<StatementLineView>,
    val status: String,
    val dueOn: LocalDate?,
    val settledAt: Instant?,
    val invoice: InvoiceView?,
)

/**
 * The brand's Billing page.
 *
 * @property freeUntil PAY-03: the last free day of the first month, while it lasts
 * @property nextPlanFeeOn when the next monthly fee is charged
 * @property nextPlan CAT-05: a plan that starts on [nextPlanFrom]
 * @property networkCollects PAY-07: whether sales are collected by the network and paid out weekly
 */
data class BrandBillingView(
    val brandId: BrandId,
    val plan: BrandPlan,
    val monthlyFeePaise: Long,
    val freeUntil: LocalDate?,
    val nextPlanFeeOn: LocalDate?,
    val nextPlan: BrandPlan?,
    val nextPlanFrom: LocalDate?,
    val networkCollects: Boolean,
    val bankAccountLast4: String?,
    val current: StatementView,
    val statements: List<StatementView>,
)

/** One order (or later refund) on a statement. */
data class StatementOrderView(
    val orderId: OrderId,
    val note: String,
    val date: LocalDate,
    val collectedPaise: Long,
    val refundsPaise: Long,
    val feesPaise: Long,
    val netPaise: Long,
)

/** A statement with its orders and who it is made out to, for the printable page. */
data class StatementDetailView(
    val statement: StatementView,
    val legalName: String,
    val gstin: String?,
    val bankAccountLast4: String?,
    val orders: List<StatementOrderView>,
)

/** Reads billing for brands. */
@Service
@Transactional(readOnly = true)
class BrandBillingQueries(
    private val billing: JdbcBilling,
    private val ledger: JdbcMoneyLedger,
    private val charges: BrandCharges,
    private val catalogue: CatalogueApi,
    private val calendar: CityCalendar,
) {
    /**
     * The brand's plan, running week and statements, newest first.
     *
     * @throws DomainException with FORBIDDEN for another brand's team (IDN-03)
     */
    @Transactional // starts the brand's plan history the first time
    fun billing(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): BrandBillingView {
        val brand = accessible(caller, brandId)
        val today = calendar.today(brand.cityId)
        val subscriptions = charges.subscriptions(brand)
        val current = PlanBilling.planOn(subscriptions, today) ?: subscriptions.first()
        val next = subscriptions.firstOrNull { it.startsOn > today }
        return BrandBillingView(
            brandId,
            BrandPlan.valueOf(current.plan),
            charges.monthlyFee(current.plan, brand.cityId).paise,
            freeUntil = current.firstPaidDay.minusDays(1).takeIf { it >= today },
            nextPlanFeeOn = if (brand.status == BrandStatus.SUSPENDED) null else nextFee(subscriptions, today),
            nextPlan = next?.let { BrandPlan.valueOf(it.plan) },
            nextPlanFrom = next?.startsOn,
            networkCollects = charges.networkCollects(brand, today),
            bankAccountLast4 = brand.bankAccountLast4,
            current = runningWeek(brand, today),
            statements = billing.statementsOf(brandId).map { it.view(brand.displayName) },
        )
    }

    /** One statement with its orders. @throws NotFoundException if it isn't this brand's */
    fun statement(
        caller: AuthenticatedUser,
        brandId: BrandId,
        statementId: UUID,
    ): StatementDetailView {
        val brand = accessible(caller, brandId)
        val row = billing.statement(statementId)?.takeIf { it.brandId == brandId } ?: throw NotFoundException("Statement", statementId)
        val orders =
            ledger.brandOrders(brandId, row.week.start, row.week.end).map {
                val totals = StatementTotals(Money.ZERO, it.lines)
                StatementOrderView(
                    it.orderId,
                    it.note,
                    it.date,
                    totals.collected.paise,
                    totals.refunds.paise,
                    totals.fees.paise,
                    totals.net.paise,
                )
            }
        return StatementDetailView(row.view(brand.displayName), brand.legalName, brand.gstin, brand.bankAccountLast4, orders)
    }

    private fun nextFee(
        subscriptions: List<PlanSubscription>,
        today: LocalDate,
    ): LocalDate? =
        generateSequence(StatementWeek.containing(today)) { it.next() }
            .take(WEEKS_AHEAD)
            .flatMap { PlanBilling.chargesDue(subscriptions, it) }
            .firstOrNull { it.from > today }
            ?.from

    // The week so far, from the ledger alone: the plan fee, storage and taxes join when it closes.
    private fun runningWeek(
        brand: BrandBillingFacts,
        today: LocalDate,
    ): StatementView {
        val week = StatementWeek(billing.billedThrough(brand.id)?.plusDays(1) ?: StatementWeek.containing(today).start)
        val row =
            StatementRow(
                UUID.randomUUID(),
                brand.cityId,
                brand.id,
                charges.planOn(brand, today),
                week,
                ledger.ordersBilled(brand.id, week.start, week.end),
                StatementTotals(ledger.brandBalanceBefore(brand.id, week.start), ledger.brandLines(brand.id, week.start, week.end)),
                StatementStatus.NIL,
                week.end,
                calendar.now(),
            )
        return row.view(brand.displayName).copy(id = null, status = "OPEN", dueOn = null)
    }

    private fun accessible(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): BrandBillingFacts {
        if (!caller.canAccessBrand(brandId)) throw DomainException(ErrorCode.FORBIDDEN, "You can only see your own brand's billing.")
        return catalogue.billingFacts(brandId) ?: throw NotFoundException("Billing for brand", brandId)
    }

    private companion object {
        const val WEEKS_AHEAD = 10
    }
}

/** The statement as the API returns it. */
internal fun StatementRow.view(brandName: String) =
    StatementView(
        id,
        brandId,
        brandName,
        week.label,
        week.start,
        week.end,
        BrandPlan.valueOf(plan),
        orderCount,
        totals.opening.paise,
        totals.collected.paise,
        totals.refunds.paise,
        totals.fees.paise,
        totals.taxes.paise,
        totals.net.paise,
        StatementLine.entries.mapNotNull { line ->
            totals.lines[line]?.let { StatementLineView(line.name, line.label, line.group.name, it.paise) }
        },
        status.name,
        dueOn,
        settledAt,
        invoice?.view(),
    )

private fun InvoiceRow.view() = InvoiceView(number, fees.paise, gst.paise, (fees + gst).paise, issuedOn)
