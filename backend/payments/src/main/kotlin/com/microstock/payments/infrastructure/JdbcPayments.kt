// Payments and refunds tables. Module: payments (module 7).

package com.microstock.payments.infrastructure

import com.microstock.payments.api.Collector
import com.microstock.payments.api.PaymentStatus
import com.microstock.payments.api.RefundChargedTo
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.PaymentId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

/** A payment row. */
data class PaymentRow(
    val id: PaymentId,
    val cityId: CityId,
    val orderId: OrderId,
    val brandId: BrandId,
    val amount: Money,
    val gateway: String,
    val gatewayRef: String,
    val collector: Collector,
    val status: PaymentStatus,
    val method: String?,
)

/** Payments and refunds. */
@Repository
class JdbcPayments(
    private val jdbc: JdbcClient,
) {
    /** Inserts a new payment. */
    fun insert(row: PaymentRow) {
        jdbc
            .sql(
                """
                INSERT INTO payments (id, city_id, order_id, brand_id, amount_paise, gateway, gateway_ref, collector, status)
                VALUES (:id, :cityId, :orderId, :brandId, :amount, :gateway, :ref, :collector, :status)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("orderId", row.orderId.value)
            .param("brandId", row.brandId.value)
            .param("amount", row.amount.paise)
            .param("gateway", row.gateway)
            .param("ref", row.gatewayRef)
            .param("collector", row.collector.name)
            .param("status", row.status.name)
            .update()
    }

    /** One payment, locked for update, or null. */
    fun lock(id: PaymentId): PaymentRow? =
        jdbc
            .sql("SELECT * FROM payments WHERE id = :id FOR UPDATE")
            .param("id", id.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** The payment of an order, or null. */
    fun forOrder(orderId: OrderId): PaymentRow? =
        jdbc
            .sql("SELECT * FROM payments WHERE order_id = :id")
            .param("id", orderId.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** Sets the status (and method, when captured). */
    fun updateStatus(
        id: PaymentId,
        status: PaymentStatus,
        method: String?,
    ) {
        jdbc
            .sql(
                """
                UPDATE payments SET status = :status, method = COALESCE(:method, method),
                    captured_at = CASE WHEN :status = 'CAPTURED' THEN now() ELSE captured_at END
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("status", status.name)
            .param("method", method)
            .update()
    }

    /** Total refunded (pending or processed) for a payment. */
    fun refunded(id: PaymentId): Money =
        Money(
            jdbc
                .sql("SELECT COALESCE(sum(amount_paise), 0) FROM refunds WHERE payment_id = :id AND status <> 'FAILED'")
                .param("id", id.value)
                .query(Long::class.java)
                .single(),
        )

    /** Records a refund. */
    @Suppress("LongParameterList")
    fun insertRefund(
        id: UUID,
        payment: PaymentRow,
        amount: Money,
        reason: String,
        gatewayRef: String,
        chargedTo: RefundChargedTo,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO refunds (id, city_id, payment_id, amount_paise, reason, gateway_ref, status, charged_to)
                VALUES (:id, :cityId, :payment, :amount, :reason, :ref, 'PROCESSED', :chargedTo)
                """.trimIndent(),
            ).param("id", id)
            .param("cityId", payment.cityId.value)
            .param("payment", payment.id.value)
            .param("amount", amount.paise)
            .param("reason", reason)
            .param("ref", gatewayRef)
            .param("chargedTo", chargedTo.name)
            .update()
    }

    private fun row(rs: ResultSet) =
        PaymentRow(
            PaymentId(rs.getObject("id", UUID::class.java)),
            CityId(rs.getObject("city_id", UUID::class.java)),
            OrderId(rs.getObject("order_id", UUID::class.java)),
            BrandId(rs.getObject("brand_id", UUID::class.java)),
            Money(rs.getLong("amount_paise")),
            rs.getString("gateway"),
            rs.getString("gateway_ref"),
            Collector.valueOf(rs.getString("collector")),
            PaymentStatus.valueOf(rs.getString("status")),
            rs.getString("method"),
        )
}
