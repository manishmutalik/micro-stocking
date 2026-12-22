// REST endpoints for billing, earnings and payouts (module 7): the brand portal's Billing page (B6), the
// stockist app's Earnings screen (K6) and the ops console's Finance page.
// Rules: IDN-03, PAY-04, PAY-05, OPS-01, OPS-02.

package com.microstock.payments.web

import com.microstock.payments.api.RefundChargedTo
import com.microstock.payments.api.RefundSummary
import com.microstock.payments.application.BrandBillingQueries
import com.microstock.payments.application.BrandBillingView
import com.microstock.payments.application.EarningsService
import com.microstock.payments.application.EarningsView
import com.microstock.payments.application.FinanceOverview
import com.microstock.payments.application.FinanceService
import com.microstock.payments.application.PayoutKind
import com.microstock.payments.application.PayoutRunView
import com.microstock.payments.application.PayoutService
import com.microstock.payments.application.StatementDetailView
import com.microstock.payments.application.StatementView
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.YearMonth
import java.time.format.DateTimeParseException
import java.util.UUID

/** Body of `POST /payouts/run` (OPS-01: a reason is required). [month] is `YYYY-MM`, for stockists. */
data class PayoutRunBody(
    val cityId: UUID,
    val kind: PayoutKind,
    val month: String? = null,
    val reason: String?,
)

/** Body of `POST /statements/{id}/received`. */
data class InvoiceReceivedBody(
    val reason: String?,
)

/** Body of `POST /payments/{orderId}/refund`: the amount and who bears it. */
data class RefundBody(
    val amountPaise: Long,
    val chargedTo: RefundChargedTo,
    val reason: String?,
)

/** Billing for brands and earnings for stockists. */
@RestController
@RequestMapping("/api/v1")
class BillingController(
    private val billing: BrandBillingQueries,
    private val earnings: EarningsService,
) {
    /** PAY-04: the brand's plan, the week so far and its weekly statements. */
    @GetMapping("/brands/{brandId}/statements")
    fun statements(
        @PathVariable brandId: UUID,
    ): BrandBillingView = billing.billing(CurrentUser.require(), BrandId(brandId))

    /** One statement with its orders, for the printable page. */
    @GetMapping("/brands/{brandId}/statements/{statementId}")
    fun statement(
        @PathVariable brandId: UUID,
        @PathVariable statementId: UUID,
    ): StatementDetailView = billing.statement(CurrentUser.require(), BrandId(brandId), statementId)

    /** PAY-05: a stockist's earnings for [month] (`YYYY-MM`, the current month by default). */
    @GetMapping("/stockists/{stockistId}/earnings")
    fun earnings(
        @PathVariable stockistId: UUID,
        @RequestParam(required = false) month: String?,
    ): EarningsView = earnings.view(CurrentUser.require(), StockistId(stockistId), month?.let(::yearMonth))
}

/** Money work of the ops console. */
@RestController
@RequestMapping("/api/v1")
class FinanceController(
    private val finance: FinanceService,
    private val payouts: PayoutService,
) {
    /** What is due, recent statements and runs, and the ledger check (PAY-01). */
    @GetMapping("/finance")
    fun overview(
        @RequestParam cityId: UUID,
    ): FinanceOverview = finance.overview(CurrentUser.require(), CityId(cityId))

    /** Every stockist's earnings for [month] (`YYYY-MM`, the current month by default). */
    @GetMapping("/finance/stockist-earnings")
    fun stockistEarnings(
        @RequestParam cityId: UUID,
        @RequestParam(required = false) month: String?,
    ): List<EarningsView> = finance.stockistEarnings(CurrentUser.require(), CityId(cityId), month?.let(::yearMonth))

    /** OPS-02: sends the payouts that are due (admins only). Running again sends only what is still unpaid. */
    @PostMapping("/payouts/run")
    fun runPayouts(
        @RequestBody body: PayoutRunBody,
    ): PayoutRunView = payouts.run(CurrentUser.require(), CityId(body.cityId), body.kind, body.month?.let(::yearMonth), body.reason)

    /** Records that a brand paid its invoice. */
    @PostMapping("/statements/{statementId}/received")
    fun invoiceReceived(
        @PathVariable statementId: UUID,
        @RequestBody body: InvoiceReceivedBody,
    ): StatementView = finance.invoiceReceived(CurrentUser.require(), statementId, body.reason)

    /** Refunds part of an order's payment, charged to the brand or to the network. */
    @PostMapping("/payments/{orderId}/refund")
    fun refund(
        @PathVariable orderId: UUID,
        @RequestBody body: RefundBody,
    ): RefundSummary = finance.refund(CurrentUser.require(), OrderId(orderId), Money(body.amountPaise), body.chargedTo, body.reason)
}

private fun yearMonth(text: String): YearMonth =
    try {
        YearMonth.parse(text)
    } catch (_: DateTimeParseException) {
        throw ValidationException("Write the month as YYYY-MM.", mapOf("field" to "month"))
    }
