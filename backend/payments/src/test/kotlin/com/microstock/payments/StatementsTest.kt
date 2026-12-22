// Unit tests for statement weeks, plan fees, taxes and outcomes. Rules: PAY-02, PAY-03, PAY-04, CAT-05.

package com.microstock.payments

import com.microstock.payments.domain.InvoiceNumbers
import com.microstock.payments.domain.PlanBilling
import com.microstock.payments.domain.PlanSubscription
import com.microstock.payments.domain.Proration
import com.microstock.payments.domain.StatementLine
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.domain.StatementTotals
import com.microstock.payments.domain.StatementWeek
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth

class StatementsTest {
    private fun date(
        month: Int,
        day: Int,
        year: Int = 2026,
    ): LocalDate = LocalDate.of(year, month, day)

    private fun weeks(
        from: LocalDate,
        count: Int,
    ) = generateSequence(StatementWeek.containing(from)) { it.next() }.take(count).toList()

    @Test
    fun `a statement week runs Monday to Sunday and is labelled for people (PAY-04)`() {
        val week = StatementWeek.containing(date(12, 20))
        assertThat(week.start).isEqualTo(date(12, 14))
        assertThat(week.end).isEqualTo(date(12, 20))
        assertThat(week.label).isEqualTo("14–20 Dec 2026")
        assertThat(StatementWeek.containing(date(12, 1)).label).isEqualTo("30 Nov – 6 Dec 2026")
        assertThat(StatementWeek.containing(date(12, 31)).label).isEqualTo("28 Dec 2026 – 3 Jan 2027")
    }

    @Test
    fun `storage of a month is billed in the week the month ends (PAY-02)`() {
        val billed = weeks(date(11, 2), 9).mapNotNull { week -> week.monthEnding?.let { it to week.start } }
        assertThat(billed).containsExactly(YearMonth.of(2026, 11) to date(11, 30), YearMonth.of(2026, 12) to date(12, 28))
    }

    @Test
    fun `storage counts the days each unit was held (PAY-02)`() {
        // 100 units for the whole of November and 50 for its last 15 days, at ₹3 per unit a month.
        val unitDays = 100L * 30 + 50 * 15
        assertThat(Proration.share(Money.ofRupees(3), unitDays, 30)).isEqualTo(Money.ofRupees(375))
    }

    @Test
    fun `Storefront's first month is free, then the rest of that month is charged by day (PAY-03)`() {
        val plan = listOf(PlanSubscription("STOREFRONT", date(10, 15), date(11, 15)))
        val charges = weeks(date(10, 12), 9).flatMap { PlanBilling.chargesDue(plan, it) }
        assertThat(charges.map { it.from }).containsExactly(date(11, 15), date(12, 1))
        assertThat(charges.map { it.amount(Money.ofRupees(799)) }).containsExactly(Money(42_613), Money.ofRupees(799))
    }

    @Test
    fun `a plan change bills the new plan from the next billing month (CAT-05)`() {
        val plans =
            listOf(
                PlanSubscription("STOREFRONT", date(10, 1), date(11, 1)),
                PlanSubscription("FULFIL", date(12, 1), date(12, 1)),
            )
        val charges = weeks(date(10, 1), 15).flatMap { PlanBilling.chargesDue(plans, it) }
        assertThat(charges.map { it.plan to it.from }).containsExactly(
            "STOREFRONT" to date(11, 1),
            "FULFIL" to date(12, 1),
            "FULFIL" to date(1, 1, 2027),
        )
    }

    @Test
    fun `money the brand is owed is paid, money it owes is invoiced or taken off the next payout (PAY-04)`() {
        assertThat(StatementStatus.of(Money(1), networkCollects = true)).isEqualTo(StatementStatus.SCHEDULED)
        assertThat(StatementStatus.of(Money(-1), networkCollects = true)).isEqualTo(StatementStatus.CARRIED)
        assertThat(StatementStatus.of(Money(-1), networkCollects = false)).isEqualTo(StatementStatus.DUE)
        assertThat(StatementStatus.of(Money.ZERO, networkCollects = true)).isEqualTo(StatementStatus.NIL)
    }

    @Test
    fun `tax collected at source is on sales less refunds, and nothing when the brand collects (PAY-07)`() {
        val rate = BasisPoints(50)
        val sales = mapOf(StatementLine.SALES to Money.ofRupees(1_000), StatementLine.REFUNDS to -Money.ofRupees(200))
        assertThat(StatementTotals(Money.ZERO, sales).collectedAtSource(rate)).isEqualTo(Money.ofRupees(4))
        val feesOnly = StatementTotals(Money.ZERO, mapOf(StatementLine.COMMISSION to -Money.ofRupees(100)))
        assertThat(feesOnly.collectedAtSource(rate)).isEqualTo(Money.ZERO)
        assertThat(feesOnly.gstOnFees(BasisPoints.ofPercent(18))).isEqualTo(Money.ofRupees(18))
    }

    @Test
    fun `invoice numbers restart each April and fit in 16 characters (PAY-04)`() {
        assertThat(InvoiceNumbers.financialYear(date(3, 31, 2027))).isEqualTo("26-27")
        assertThat(InvoiceNumbers.financialYear(date(4, 1, 2027))).isEqualTo("27-28")
        assertThat(InvoiceNumbers.format("26-27", 12)).isEqualTo("MS/26-27/000012").hasSizeLessThanOrEqualTo(16)
    }
}
