// The payout run an admin starts from the ops console: brand statements that are due, or a finished
// month's stockist earnings. Module: payments (module 7).
// Rules: OPS-01 (reason, audited), OPS-02 (admin only), PAY-04, PAY-05, RPT-01.

package com.microstock.payments.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.identity.api.StockistPayee
import com.microstock.payments.api.PAYMENTS_MODULE
import com.microstock.payments.api.PayoutSent
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.infrastructure.JdbcBilling
import com.microstock.payments.infrastructure.JdbcMoneyLedger
import com.microstock.payments.infrastructure.JdbcPayouts
import com.microstock.payments.infrastructure.PayoutRow
import com.microstock.payments.infrastructure.PayoutRunRow
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Which payouts a run sends. */
enum class PayoutKind { BRANDS, STOCKISTS }

/** A payout run as the ops console shows it. */
data class PayoutRunView(
    val id: UUID,
    val kind: PayoutKind,
    val period: String,
    val reason: String,
    val sentCount: Int,
    val failedCount: Int,
    val totalPaise: Long,
    val createdAt: Instant,
)

/** Runs payouts. Each one commits on its own, so a run that stops half way can simply be started again. */
@Service
class PayoutService(
    private val steps: PayoutSteps,
    private val billing: JdbcBilling,
    private val earnings: EarningsService,
    private val calendar: CityCalendar,
) {
    /**
     * Sends every payout of [kind] that is due and not sent yet; ones that failed before are tried again.
     *
     * @param month the finished month to pay stockists for (needed for `STOCKISTS`)
     * @throws DomainException with FORBIDDEN unless the caller is an admin (OPS-02)
     * @throws ValidationException without a reason, or for a month that isn't over
     */
    fun run(
        caller: AuthenticatedUser,
        cityId: CityId,
        kind: PayoutKind,
        month: YearMonth?,
        reason: String?,
    ): PayoutRunView {
        if (Role.ADMIN !in caller.roles) throw DomainException(ErrorCode.FORBIDDEN, "Only an admin can run payouts.")
        val why = reason?.trim()?.ifBlank { null } ?: throw ValidationException("Please give a reason.", mapOf("field" to "reason"))
        val runId = UUID.randomUUID()
        val today = calendar.today(cityId)
        val (period, results) =
            when (kind) {
                PayoutKind.BRANDS -> {
                    val due = billing.inStatus(cityId, StatementStatus.SCHEDULED).filter { it.dueOn <= today }
                    "Due by ${today.format(DAY)}" to due.mapNotNull { steps.payBrand(it.id, runId) }
                }
                PayoutKind.STOCKISTS -> {
                    if (month == null || month >= YearMonth.from(today)) {
                        throw ValidationException("Choose a month that is over.", mapOf("field" to "month"))
                    }
                    month.format(MONTH) to earnings.payeesIn(cityId, month).mapNotNull { steps.payStockist(it, month, runId) }
                }
            }
        return steps.finish(
            caller,
            PayoutRunRow(
                runId,
                cityId,
                kind.name,
                period,
                why,
                caller.auditLabel(),
                results.count { it.sent },
                results.count { !it.sent },
                results.filter { it.sent }.map { it.amount }.sum(),
                calendar.now(),
            ),
        )
    }

    private companion object {
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
    }
}

/** The transactional steps of [PayoutService]. */
@Service
class PayoutSteps(
    private val payouts: JdbcPayouts,
    private val billing: JdbcBilling,
    private val ledger: JdbcMoneyLedger,
    private val earnings: EarningsService,
    private val catalogue: CatalogueApi,
    private val gateway: PayoutGateway,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
    private val calendar: CityCalendar,
) {
    /** PAY-04: sends one scheduled statement payout; null if another run already did. */
    @Transactional
    fun payBrand(
        statementId: UUID,
        runId: UUID,
    ): PayoutRow? {
        val statement = billing.statement(statementId, lock = true)?.takeIf { it.status == StatementStatus.SCHEDULED } ?: return null
        val name = catalogue.billingFacts(statement.brandId)?.legalName ?: "Brand"
        val payout =
            send(PayoutTo("BRAND", statement.brandId.value, name), statement.cityId, statement.id, statement.totals.net, runId)
        if (payout.sent) {
            billing.settle(statement.id, StatementStatus.PAID, calendar.now())
            ledger.post(
                LedgerTransaction(
                    statement.cityId,
                    "BRAND_PAID",
                    statement.id,
                    calendar.today(statement.cityId),
                    "Payout for ${statement.week.label}",
                    Postings.brandPaid(statement.totals.net),
                    statement.brandId,
                ),
            )
        }
        return payout
    }

    /** PAY-05, RPT-01: freezes and pays one stockist's month; null if it was paid before or came to nothing. */
    @Transactional
    fun payStockist(
        payee: StockistPayee,
        month: YearMonth,
        runId: UUID,
    ): PayoutRow? {
        payouts.lockRuns(payee.cityId)
        val row = earnings.freeze(payee, month)
        val net = row.earnings.net
        if (net.isZero || payouts.payoutFor(row.id)?.sent == true) return null
        val label = month.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))
        val today = calendar.today(payee.cityId)
        ledger.post(
            LedgerTransaction(
                payee.cityId,
                "STOCKIST_EARNED",
                row.id,
                today,
                "Earnings $label",
                Postings.stockistEarned(row.earnings),
                stockistId = payee.id,
            ),
        )
        val payout = send(PayoutTo("STOCKIST", payee.id.value, payee.displayName), payee.cityId, row.id, net, runId)
        if (payout.sent) {
            ledger.post(
                LedgerTransaction(
                    payee.cityId,
                    "STOCKIST_PAID",
                    row.id,
                    today,
                    "Payout $label",
                    Postings.stockistPaid(net),
                    stockistId = payee.id,
                ),
            )
            outbox.append(PAYMENTS_MODULE, PayoutSent(payee.id, label, net.paise, payee.cityId))
        }
        return payout
    }

    /** OPS-01: stores the run and its audit entry. */
    @Transactional
    fun finish(
        caller: AuthenticatedUser,
        run: PayoutRunRow,
    ): PayoutRunView {
        payouts.insertRun(run)
        audit.record(
            AuditEntry(
                AuditCategory.MONEY,
                "payouts.run",
                "PayoutRun",
                run.id.toString(),
                caller.auditLabel(),
                run.cityId,
                run.reason,
                after =
                    mapOf(
                        "kind" to run.kind,
                        "period" to run.period,
                        "sent" to run.sentCount,
                        "failed" to run.failedCount,
                        "totalPaise" to run.total.paise,
                    ),
            ),
        )
        return run.view()
    }

    private fun send(
        to: PayoutTo,
        cityId: CityId,
        referenceId: UUID,
        amount: Money,
        runId: UUID,
    ): PayoutRow {
        val result = gateway.send(to, amount, referenceId)
        val row =
            PayoutRow(
                UUID.randomUUID(),
                cityId,
                BrandId(to.id).takeIf { to.kind == "BRAND" },
                StockistId(to.id).takeIf { to.kind == "STOCKIST" },
                referenceId,
                amount,
                result is PayoutResult.Sent,
                gateway.name,
                (result as? PayoutResult.Sent)?.reference,
                (result as? PayoutResult.Failed)?.reason,
                runId,
                calendar.now(),
            )
        payouts.savePayout(row)
        return row
    }
}

/** The run as the API returns it. */
internal fun PayoutRunRow.view() =
    PayoutRunView(id, PayoutKind.valueOf(kind), period, reason, sentCount, failedCount, total.paise, createdAt)
