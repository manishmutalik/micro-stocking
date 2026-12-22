// Books every movement of brand and customer money in the ledger, on a day that is still open for the
// brand. Module: payments (module 7). Rules: PAY-01, PAY-02, PAY-04, PAY-07, ORD-05.

package com.microstock.payments.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.payments.api.Collector
import com.microstock.payments.api.DeliveredOrder
import com.microstock.payments.api.RefundChargedTo
import com.microstock.payments.domain.LedgerEntry
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.OrderFees
import com.microstock.payments.domain.Postings
import com.microstock.payments.domain.StatementWeek
import com.microstock.payments.infrastructure.JdbcBilling
import com.microstock.payments.infrastructure.JdbcMoneyLedger
import com.microstock.payments.infrastructure.JdbcPayments
import com.microstock.payments.infrastructure.PaymentRow
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Ledger bookings. Every method runs in the transaction that changes the money (PAY-01). */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class MoneyBooks(
    private val ledger: JdbcMoneyLedger,
    private val billing: JdbcBilling,
    private val payments: JdbcPayments,
    private val catalogue: CatalogueApi,
    private val calendar: CityCalendar,
) {
    /** PAY-07: a customer payment arrived. Nothing to book when the brand's own account received it. */
    fun captured(payment: PaymentRow) {
        if (payment.collector != Collector.NETWORK) return
        ledger.post(
            LedgerTransaction(
                payment.cityId,
                "PAYMENT_CAPTURED",
                payment.id.value,
                calendar.today(payment.cityId),
                "Customer payment",
                Postings.captured(payment.amount),
                payment.brandId,
                orderId = payment.orderId,
            ),
        )
    }

    /** A refund was made. Who bears it is [chargedTo]; PAY-07 decides whose account it left. */
    fun refunded(
        payment: PaymentRow,
        refundId: UUID,
        amount: Money,
        chargedTo: RefundChargedTo,
        reason: String,
    ) {
        val date = openDate(payment.brandId, payment.cityId, calendar.today(payment.cityId))
        val delivered = ledger.isBooked(ORDER_FEES, payment.orderId.value)
        val chargedToBrand = chargedTo == RefundChargedTo.BRAND
        val entries =
            when {
                payment.collector == Collector.NETWORK -> Postings.refundedByNetwork(amount, chargedToBrand, delivered)
                chargedToBrand -> emptyList()
                else -> Postings.refundCoveredForBrand(amount)
            }
        book(entries, "REFUND", refundId, date, reason, payment)
    }

    /**
     * An order was cancelled before delivery. Its refund came out of the deposit; whatever an earlier
     * network-borne refund left there goes back to the network. Nothing happens while money is still to be refunded.
     */
    fun cancelled(orderId: OrderId) {
        val payment = payments.forOrder(orderId)?.takeIf { it.collector == Collector.NETWORK } ?: return
        val date = openDate(payment.brandId, payment.cityId, calendar.today(payment.cityId))
        if (ledger.isBooked(ORDER_FEES, orderId.value) || payments.refunded(payment.id) != payment.amount) return
        book(Postings.depositReleased(ledger.depositHeld(orderId)), "DEPOSIT_RELEASED", orderId.value, date, "Order cancelled", payment)
    }

    /**
     * PAY-02, PAY-04: an order was delivered: its sale becomes the brand's money (when the network collected
     * it) and its fees are charged at the rates stored on the order (ORD-05). Booking twice does nothing.
     */
    fun delivered(order: DeliveredOrder) {
        val date = openDate(order.brandId, order.cityId, calendar.dateOf(order.deliveredAt, order.cityId))
        if (ledger.isBooked(ORDER_FEES, order.orderId.value)) return
        val note = "Order ${order.orderCode}"
        val payment = payments.forOrder(order.orderId)
        if (payment?.collector == Collector.NETWORK) {
            val sale = Postings.sale(order.items, order.customerDelivery, ledger.depositHeld(order.orderId))
            book(sale, "ORDER_SALE", order.orderId.value, date, note, payment)
        }
        val fees = OrderFees(order.items.percentOf(order.commission), order.orderFee, order.deliveryCharge)
        ledger.post(
            LedgerTransaction(
                order.cityId,
                ORDER_FEES,
                order.orderId.value,
                date,
                note,
                Postings.orderFees(fees),
                order.brandId,
                orderId = order.orderId,
            ),
        )
    }

    /** Whether the order's fees are in the ledger already. */
    fun isDelivered(orderId: OrderId): Boolean = ledger.isBooked(ORDER_FEES, orderId.value)

    /**
     * Locks the brand's billing and moves [date] to the first day no statement covers yet, so a statement
     * that was issued never changes.
     */
    fun openDate(
        brandId: BrandId,
        cityId: CityId,
        date: LocalDate,
    ): LocalDate {
        val start = catalogue.billingFacts(brandId)?.let { calendar.dateOf(it.verifiedAt, cityId) } ?: date
        val billedThrough = billing.lockBilledThrough(brandId, cityId, StatementWeek.containing(start).start.minusDays(1))
        return maxOf(date, billedThrough.plusDays(1))
    }

    @Suppress("LongParameterList")
    private fun book(
        entries: List<LedgerEntry>,
        kind: String,
        referenceId: UUID,
        date: LocalDate,
        note: String,
        payment: PaymentRow,
    ) {
        ledger.post(
            LedgerTransaction(
                payment.cityId,
                kind,
                referenceId,
                date,
                note,
                entries,
                payment.brandId,
                orderId = payment.orderId,
            ),
        )
    }

    private companion object {
        const val ORDER_FEES = "ORDER_FEES"
    }
}

/** Dates in a city's own time zone: statements and pay months follow the local calendar. */
@Service
class CityCalendar(
    private val cities: CityDirectory,
    private val clock: Clock,
) {
    /** Now. */
    fun now(): Instant = clock.instant()

    /** Today in the city. */
    fun today(cityId: CityId): LocalDate = dateOf(now(), cityId)

    /** The city date of [at]. */
    fun dateOf(
        at: Instant,
        cityId: CityId,
    ): LocalDate = at.atZone(zone(cityId)).toLocalDate()

    /** The first moment of [date] in the city. */
    fun startOf(
        date: LocalDate,
        cityId: CityId,
    ): Instant = date.atStartOfDay(zone(cityId)).toInstant()

    private fun zone(cityId: CityId): ZoneId = requireNotNull(cities.city(cityId)) { "Unknown city $cityId" }.timezone
}
