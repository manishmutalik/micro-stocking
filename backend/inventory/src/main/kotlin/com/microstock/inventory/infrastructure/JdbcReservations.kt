// Database access for checkout holds. Module: inventory (module 3). Rules: INV-04, INV-05.

package com.microstock.inventory.infrastructure

import com.microstock.inventory.api.ReservationStatus
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.ReservationId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

/** A reservation row. */
data class ReservationRow(
    val id: ReservationId,
    val cityId: CityId,
    val orderId: OrderId,
    val stockistId: StockistId,
    val status: ReservationStatus,
    val expiresAt: Instant,
)

/** Units held from one batch. */
data class ReservationLineRow(
    val reservationId: ReservationId,
    val batchId: StockBatchId,
    val skuId: SkuId,
    val quantity: Int,
)

/** Reservations and their lines. */
@Repository
class JdbcReservations(
    private val jdbc: JdbcClient,
) {
    /** Saves a new reservation with its lines. */
    fun insert(
        row: ReservationRow,
        lines: List<ReservationLineRow>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO reservations (id, city_id, order_id, stockist_id, status, expires_at)
                VALUES (:id, :cityId, :orderId, :stockistId, :status, :expiresAt)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("orderId", row.orderId.value)
            .param("stockistId", row.stockistId.value)
            .param("status", row.status.name)
            .param("expiresAt", java.sql.Timestamp.from(row.expiresAt))
            .update()
        lines.forEach { l ->
            jdbc
                .sql(
                    """
                    INSERT INTO reservation_lines (reservation_id, batch_id, city_id, sku_id, quantity)
                    VALUES (:reservationId, :batchId, :cityId, :skuId, :quantity)
                    """.trimIndent(),
                ).param("reservationId", row.id.value)
                .param("batchId", l.batchId.value)
                .param("cityId", row.cityId.value)
                .param("skuId", l.skuId.value)
                .param("quantity", l.quantity)
                .update()
        }
    }

    /** One reservation, or null; [forUpdate] locks it against a concurrent confirm, release or expiry. */
    fun find(
        id: ReservationId,
        forUpdate: Boolean = false,
    ): ReservationRow? =
        jdbc
            .sql("SELECT * FROM reservations WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** Every reservation of an order (open and closed), oldest first. */
    fun forOrder(orderId: OrderId): List<ReservationRow> =
        jdbc
            .sql("SELECT * FROM reservations WHERE order_id = :id ORDER BY created_at, id")
            .param("id", orderId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** The open (active, confirmed or picked) reservation of an order at one stockist, or null. */
    fun openForOrderAt(
        orderId: OrderId,
        stockistId: StockistId,
    ): ReservationRow? =
        jdbc
            .sql(
                """
                SELECT * FROM reservations
                WHERE order_id = :order AND stockist_id = :stockist AND status IN ('ACTIVE', 'CONFIRMED', 'PICKED')
                """.trimIndent(),
            ).param("order", orderId.value)
            .param("stockist", stockistId.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** The lines of a reservation. */
    fun lines(id: ReservationId): List<ReservationLineRow> =
        jdbc
            .sql("SELECT * FROM reservation_lines WHERE reservation_id = :id")
            .param("id", id.value)
            .query { rs, _ ->
                ReservationLineRow(
                    ReservationId(rs.getObject("reservation_id", UUID::class.java)),
                    StockBatchId(rs.getObject("batch_id", UUID::class.java)),
                    SkuId(rs.getObject("sku_id", UUID::class.java)),
                    rs.getInt("quantity"),
                )
            }.list()

    /** INV-05: IDs of active reservations whose hold ran out before [now]. */
    fun expiredActive(
        now: Instant,
        limit: Int,
    ): List<ReservationId> =
        jdbc
            .sql("SELECT id FROM reservations WHERE status = 'ACTIVE' AND expires_at < :now ORDER BY expires_at LIMIT :limit")
            .param("now", java.sql.Timestamp.from(now))
            .param("limit", limit)
            .query { rs, _ -> ReservationId(rs.getObject("id", UUID::class.java)) }
            .list()

    /** Active (unconfirmed) reservations at one stockist. */
    fun activeAtStockist(stockistId: StockistId): List<ReservationId> =
        jdbc
            .sql("SELECT id FROM reservations WHERE status = 'ACTIVE' AND stockist_id = :id")
            .param("id", stockistId.value)
            .query { rs, _ -> ReservationId(rs.getObject("id", UUID::class.java)) }
            .list()

    /** Moves a reservation to [status]; closing statuses record when. */
    fun updateStatus(
        id: ReservationId,
        status: ReservationStatus,
    ) {
        jdbc
            .sql(
                """
                UPDATE reservations SET status = :status,
                       closed_at = CASE WHEN :status IN ('RELEASED', 'EXPIRED', 'PICKED') THEN now() END
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("status", status.name)
            .update()
    }

    private fun row(rs: ResultSet) =
        ReservationRow(
            id = ReservationId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            orderId = OrderId(rs.getObject("order_id", UUID::class.java)),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            status = ReservationStatus.valueOf(rs.getString("status")),
            expiresAt = rs.getTimestamp("expires_at").toInstant(),
        )
}
