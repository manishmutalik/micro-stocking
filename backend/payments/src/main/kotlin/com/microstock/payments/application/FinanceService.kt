// The ops console's Finance page: what is due, the last runs, whether the ledger balances, and two money
// actions ops can take. Module: payments (module 7).
// Rules: PAY-01, PAY-04, OPS-01 (reason, audited), OPS-02 (ops may refund; payouts are admin-only).

package com.microstock.payments.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.payments.api.PaymentsApi
import com.microstock.payments.api.RefundChargedTo
import com.microstock.payments.api.RefundSummary
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.infrastructure.JdbcBilling
import com.microstock.payments.infrastructure.JdbcMoneyLedger
import com.microstock.payments.infrastructure.JdbcPayouts
import com.microstock.payments.infrastructure.StatementRow
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.YearMonth
import java.util.UUID

/** An account's balance; debits are positive. */
data class AccountBalanceView(
    val account: String,
    val balancePaise: Long,
)

/**
 * The Finance page.
 *
 * @property dueNowPaise scheduled brand payouts whose day has come
 * @property scheduledPaise every scheduled brand payout, due or not
 * @property owedByBrandsPaise invoices brands haven't paid
 * @property ledgerBalanced PAY-01: every account together sums to zero
 */
data class FinanceOverview(
    val dueNowCount: Int,
    val dueNowPaise: Long,
    val scheduledPaise: Long,
    val owedByBrandsPaise: Long,
    val ledgerBalanced: Boolean,
    val accounts: List<AccountBalanceView>,
    val statements: List<StatementView>,
    val runs: List<PayoutRunView>,
)

/** Finance for ops. */
@Service
class FinanceService(
    private val billing: JdbcBilling,
    private val ledger: JdbcMoneyLedger,
    private val payouts: JdbcPayouts,
    private val earnings: EarningsService,
    private val payments: PaymentsApi,
    private val catalogue: CatalogueApi,
    private val audit: AuditLog,
    private val calendar: CityCalendar,
) {
    /** The Finance page of [cityId]. */
    @Transactional(readOnly = true)
    fun overview(
        caller: AuthenticatedUser,
        cityId: CityId,
    ): FinanceOverview {
        requireOps(caller)
        val scheduled = billing.inStatus(cityId, StatementStatus.SCHEDULED)
        val dueNow = scheduled.filter { it.dueOn <= calendar.today(cityId) }
        val balances = ledger.balances(cityId)
        val names = catalogue.billableBrands(cityId).associate { it.id to it.displayName }
        return FinanceOverview(
            dueNow.size,
            total(dueNow).paise,
            total(scheduled).paise,
            -total(billing.inStatus(cityId, StatementStatus.DUE)).paise,
            balances.values.sum().isZero,
            balances.entries.sortedBy { it.key }.map { (account, balance) -> AccountBalanceView(account.name, balance.paise) },
            billing.recent(cityId, STATEMENTS_SHOWN).map { it.view(names[it.brandId] ?: "Brand") },
            payouts.recentRuns(cityId, RUNS_SHOWN).map { it.view() },
        )
    }

    /** Every stockist's pay for [month] (`null` for the current month). */
    @Transactional(readOnly = true)
    fun stockistEarnings(
        caller: AuthenticatedUser,
        cityId: CityId,
        month: YearMonth?,
    ): List<EarningsView> {
        requireOps(caller)
        val current = YearMonth.from(calendar.today(cityId))
        return earnings.forCity(cityId, minOf(month ?: current, current))
    }

    /**
     * A brand paid its invoice.
     *
     * @throws ValidationException without a reason, or if the statement isn't waiting for a payment
     */
    @Transactional
    fun invoiceReceived(
        caller: AuthenticatedUser,
        statementId: UUID,
        reason: String?,
    ): StatementView {
        requireOps(caller)
        val why = required(reason)
        val statement = billing.statement(statementId, lock = true) ?: throw NotFoundException("Statement", statementId)
        if (statement.status != StatementStatus.DUE) throw ValidationException("This statement isn't waiting for a payment.")
        val amount = -statement.totals.net
        billing.settle(statementId, StatementStatus.RECEIVED, calendar.now())
        ledger.post(
            LedgerTransaction(
                statement.cityId,
                "INVOICE_RECEIVED",
                statementId,
                calendar.today(statement.cityId),
                "Invoice payment for ${statement.week.label}",
                Postings.invoiceReceived(amount),
                statement.brandId,
            ),
        )
        record(
            caller,
            "statement.received",
            "Statement",
            statementId.toString(),
            statement.cityId,
            why,
            mapOf("amountPaise" to amount.paise),
        )
        val name = catalogue.billingFacts(statement.brandId)?.displayName ?: "Brand"
        return requireNotNull(billing.statement(statementId)).view(name)
    }

    /**
     * Refunds part of an order's payment, for problems no automatic rule covers.
     *
     * @param chargedTo whether the brand or the network bears it
     * @throws ValidationException without a reason or an amount
     */
    @Transactional
    fun refund(
        caller: AuthenticatedUser,
        orderId: OrderId,
        amount: Money,
        chargedTo: RefundChargedTo,
        reason: String?,
    ): RefundSummary {
        requireOps(caller)
        val why = required(reason)
        if (amount <= Money.ZERO) throw ValidationException("Please enter an amount above zero.", mapOf("field" to "amountPaise"))
        val refund = payments.refund(orderId, amount, why, chargedTo)
        val after = mapOf("amountPaise" to amount.paise, "chargedTo" to chargedTo.name)
        record(caller, "payment.refunded", "Order", orderId.toString(), null, why, after)
        return refund
    }

    private fun total(statements: List<StatementRow>): Money = statements.map { it.totals.net }.sum()

    private fun requireOps(caller: AuthenticatedUser) {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can see finance.")
    }

    private fun required(reason: String?): String =
        reason?.trim()?.ifBlank { null } ?: throw ValidationException("Please give a reason.", mapOf("field" to "reason"))

    @Suppress("LongParameterList")
    private fun record(
        caller: AuthenticatedUser,
        action: String,
        entityType: String,
        entityId: String,
        cityId: CityId?,
        reason: String,
        after: Map<String, Any>,
    ) {
        audit.record(AuditEntry(AuditCategory.MONEY, action, entityType, entityId, caller.auditLabel(), cityId, reason, after = after))
    }

    private companion object {
        const val STATEMENTS_SHOWN = 60
        const val RUNS_SHOWN = 10
    }
}
