// Unit tests for stockist monthly pay. Rule: PAY-05.

package com.microstock.payments

import com.microstock.payments.domain.EarningsLine
import com.microstock.payments.domain.PayRates
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.StockistMonth
import com.microstock.payments.domain.StockistPay
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth

class StockistPayTest {
    private val rates =
        PayRates(
            retainer = Money.ofRupees(1_200),
            perOrder = Money.ofRupees(15),
            bonusPerOrder = Money.ofRupees(5),
            storagePerUnitMonth = Money.ofRupees(2),
            firstMonthGuarantee = Money.ofRupees(3_000),
            minAccuracy = BasisPoints(9_800),
            minOnTime = BasisPoints(9_700),
            tds = BasisPoints(200),
        )

    // Design K6: 144 orders and 300 units held all month.
    private val designMonth =
        StockistMonth(
            month = YearMonth.of(2026, 11),
            approvedOn = LocalDate.of(2026, 8, 1),
            active = true,
            packedOrders = 144,
            accuracyBps = 9_900,
            onTimeBps = 9_800,
            unitsStored = 300,
            unitDays = 300L * 30,
        )

    @Test
    fun `pay is retainer, orders, bonus and storage less TDS, as on design K6 (PAY-05)`() {
        val pay = StockistPay.earnings(designMonth, rates)
        assertThat(pay.lines).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                EarningsLine.RETAINER to Money.ofRupees(1_200),
                EarningsLine.ORDERS to Money.ofRupees(2_160),
                EarningsLine.ACCURACY_BONUS to Money.ofRupees(720),
                EarningsLine.STORAGE to Money.ofRupees(600),
            ),
        )
        assertThat(pay.gross).isEqualTo(Money.ofRupees(4_680))
        assertThat(pay.tds).isEqualTo(Money.ofRupees(94))
        assertThat(pay.net).isEqualTo(Money.ofRupees(4_586))
    }

    @Test
    fun `the accuracy bonus needs both quality thresholds and a stock count (PAY-05)`() {
        fun bonus(
            accuracy: Int?,
            onTime: Int?,
        ) = StockistPay.earnings(designMonth.copy(accuracyBps = accuracy, onTimeBps = onTime), rates).lines[EarningsLine.ACCURACY_BONUS]
        assertThat(bonus(9_800, 9_700)).isEqualTo(Money.ofRupees(720))
        assertThat(bonus(9_799, 9_700)).isNull()
        assertThat(bonus(9_800, 9_699)).isNull()
        assertThat(bonus(null, 10_000)).isNull()
    }

    @Test
    fun `the first month is topped up to the guarantee for the days since approval (PAY-05)`() {
        val joined = designMonth.copy(approvedOn = LocalDate.of(2026, 11, 16), packedOrders = 10, accuracyBps = null, unitDays = 0)
        val pay = StockistPay.earnings(joined, rates)
        assertThat(pay.lines).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                EarningsLine.RETAINER to Money.ofRupees(600),
                EarningsLine.ORDERS to Money.ofRupees(150),
                EarningsLine.GUARANTEE_TOP_UP to Money.ofRupees(750),
            ),
        )
    }

    @Test
    fun `after the first month there is no top-up, and a suspended stockist gets no retainer (PAY-05)`() {
        val quiet = designMonth.copy(packedOrders = 1, unitDays = 0, active = false, accuracyBps = null)
        assertThat(StockistPay.earnings(quiet, rates).lines).containsOnlyKeys(EarningsLine.ORDERS)
    }

    @Test
    fun `earnings and tax kept back balance in the ledger (PAY-01, PAY-05)`() {
        val pay = StockistPay.earnings(designMonth, rates)
        assertThat((Postings.stockistEarned(pay) + Postings.stockistPaid(pay.net)).map { it.debit }.sum()).isEqualTo(Money.ZERO)
    }
}
