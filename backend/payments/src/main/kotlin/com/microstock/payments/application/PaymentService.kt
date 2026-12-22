// Starting, capturing, cancelling and refunding customer payments. Module: payments (module 7).
// Rules: ORD-02 (prepaid only), ORD-07 (automatic refunds), PAY-01, PAY-07.

package com.microstock.payments.application

import com.microstock.payments.api.Collector
import com.microstock.payments.api.PAYMENTS_MODULE
import com.microstock.payments.api.PaymentCaptured
import com.microstock.payments.api.PaymentStatus
import com.microstock.payments.api.PaymentSummary
import com.microstock.payments.api.PaymentsApi
import com.microstock.payments.api.RefundChargedTo
import com.microstock.payments.api.RefundIssued
import com.microstock.payments.api.RefundSummary
import com.microstock.payments.infrastructure.JdbcPayments
import com.microstock.payments.infrastructure.PaymentRow
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.PaymentId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Payment use cases, behind [PaymentsApi] for other modules. */
@Service
class PaymentService(
    private val payments: JdbcPayments,
    private val gateway: PaymentGateway,
    private val outbox: EventOutbox,
    private val books: MoneyBooks,
    private val settings: SettingsService,
) : PaymentsApi {
    @Transactional
    override fun start(
        orderId: OrderId,
        brandId: BrandId,
        cityId: CityId,
        amount: Money,
    ): PaymentSummary {
        payments.forOrder(orderId)?.let { return summary(it) }
        val collector = Collector.valueOf(settings.choice(SettingKey.PAYMENTS_STOREFRONT_COLLECTOR, cityId))
        val row =
            PaymentRow(
                PaymentId.new(),
                cityId,
                orderId,
                brandId,
                amount,
                gateway.name,
                gateway.createOrder(amount, orderId.toString(), GatewayAccount(collector, brandId)),
                collector,
                PaymentStatus.CREATED,
                null,
            )
        payments.insert(row)
        return summary(row)
    }

    @Transactional(readOnly = true)
    override fun forOrder(orderId: OrderId): PaymentSummary? = payments.forOrder(orderId)?.let(::summary)

    /**
     * Marks the payment captured (a gateway webhook in production; the demo UPI sheet here) and
     * publishes `PaymentCaptured`. Capturing twice does nothing.
     *
     * @throws DomainException with CONFLICT if the payment was cancelled (the checkout hold expired)
     */
    @Transactional
    fun capture(
        id: PaymentId,
        method: String,
    ): PaymentSummary {
        val payment = payments.lock(id) ?: throw NotFoundException("Payment", id)
        when (payment.status) {
            PaymentStatus.CAPTURED -> return summary(payment)
            PaymentStatus.CANCELLED, PaymentStatus.FAILED ->
                throw DomainException(ErrorCode.CONFLICT, "This payment can no longer be completed. Please place the order again.")
            PaymentStatus.CREATED -> Unit
        }
        payments.updateStatus(id, PaymentStatus.CAPTURED, method)
        books.captured(payment)
        outbox.append(PAYMENTS_MODULE, PaymentCaptured(id, payment.orderId, payment.amount.paise, payment.cityId))
        return summary(requireNotNull(payments.lock(id)))
    }

    @Transactional
    override fun refund(
        orderId: OrderId,
        amount: Money,
        reason: String,
        chargedTo: RefundChargedTo,
    ): RefundSummary {
        val payment = payments.forOrder(orderId)?.let { payments.lock(it.id) } ?: throw NotFoundException("Payment for order", orderId)
        val left = payment.amount - payments.refunded(payment.id)
        if (payment.status != PaymentStatus.CAPTURED || amount.paise <= 0 || amount > left) {
            throw DomainException(ErrorCode.CONFLICT, "There is nothing left to refund on this order.")
        }
        val id = UUID.randomUUID()
        val gatewayRef = gateway.refund(payment.gatewayRef, amount, GatewayAccount(payment.collector, payment.brandId))
        payments.insertRefund(id, payment, amount, reason, gatewayRef, chargedTo)
        books.refunded(payment, id, amount, chargedTo, reason)
        outbox.append(PAYMENTS_MODULE, RefundIssued(id, payment.id, orderId, amount.paise, reason, payment.cityId))
        return RefundSummary(id, amount.paise, reason, "PROCESSED")
    }

    @Transactional
    override fun cancel(orderId: OrderId) {
        val payment = payments.forOrder(orderId) ?: return
        if (payment.status == PaymentStatus.CREATED) payments.updateStatus(payment.id, PaymentStatus.CANCELLED, null)
    }

    private fun summary(row: PaymentRow) =
        PaymentSummary(
            row.id,
            row.orderId,
            row.amount.paise,
            row.gateway,
            row.gatewayRef,
            row.status,
            row.method,
            payments.refunded(row.id).paise,
        )
}
