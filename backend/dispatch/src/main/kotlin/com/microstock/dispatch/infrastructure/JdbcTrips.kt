// Database access for trips and their drops. Module: dispatch (module 5). Rules: DSP-04, DSP-05, DSP-06.

package com.microstock.dispatch.infrastructure

import com.microstock.dispatch.domain.TripStatus
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.TripId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** A trip row. */
data class TripRow(
    val id: TripId,
    val cityId: CityId,
    val slotId: UUID,
    val stockistId: StockistId,
    val dropAreaId: AreaId,
    val carrierCode: String?,
    val status: TripStatus,
    val tripCode: String,
    val quotePaise: Long?,
    val pricePaise: Long?,
    val plannedAt: Instant,
    val bookedAt: Instant?,
    val pickedUpAt: Instant?,
)

/** A drop row with the assignments (order parts) in it. */
data class DropRow(
    val id: UUID,
    val tripId: TripId,
    val sequence: Int,
    val dropKey: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val status: String,
    val assignmentIds: List<UUID>,
    val orderIds: List<OrderId>,
)

/** Trips, drops and the parts in each drop. */
@Repository
class JdbcTrips(
    private val jdbc: JdbcClient,
) {
    /** Saves a planned trip. */
    fun insert(row: TripRow) {
        jdbc
            .sql(
                """
                INSERT INTO trips (id, city_id, slot_id, stockist_id, drop_area_id, carrier_code, status, trip_code, quote_paise, planned_at)
                VALUES (:id, :cityId, :slotId, :stockistId, :areaId, :carrier, :status, :code, :quote, :plannedAt)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("slotId", row.slotId)
            .param("stockistId", row.stockistId.value)
            .param("areaId", row.dropAreaId.value)
            .param("carrier", row.carrierCode)
            .param("status", row.status.name)
            .param("code", row.tripCode)
            .param("quote", row.quotePaise)
            .param("plannedAt", Timestamp.from(row.plannedAt))
            .update()
    }

    /** Saves a drop and the order parts it carries (DSP-05). */
    @Suppress("LongParameterList")
    fun insertDrop(
        trip: TripRow,
        sequence: Int,
        dropKey: String,
        label: String,
        latitude: Double,
        longitude: Double,
        parts: List<Pair<UUID, OrderId>>,
    ) {
        val dropId =
            com.microstock.shared.api.ids.UuidV7
                .next()
        jdbc
            .sql(
                """
                INSERT INTO trip_drops (id, trip_id, city_id, sequence, drop_key, label, latitude, longitude)
                VALUES (:id, :tripId, :cityId, :seq, :key, :label, :lat, :lng)
                """.trimIndent(),
            ).param("id", dropId)
            .param("tripId", trip.id.value)
            .param("cityId", trip.cityId.value)
            .param("seq", sequence)
            .param("key", dropKey)
            .param("label", label)
            .param("lat", latitude)
            .param("lng", longitude)
            .update()
        parts.forEach { (assignmentId, orderId) ->
            jdbc
                .sql("INSERT INTO trip_drop_parts (drop_id, assignment_id, city_id, order_id) VALUES (:drop, :assignment, :cityId, :order)")
                .param("drop", dropId)
                .param("assignment", assignmentId)
                .param("cityId", trip.cityId.value)
                .param("order", orderId.value)
                .update()
        }
    }

    /** One trip, or null; [forUpdate] locks it. */
    fun find(
        id: TripId,
        forUpdate: Boolean = false,
    ): TripRow? =
        jdbc
            .sql("SELECT * FROM trips WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** The trips of a slot, by stockist. */
    fun forSlot(slotId: UUID): List<TripRow> =
        jdbc
            .sql("SELECT * FROM trips WHERE slot_id = :slot AND status <> 'CANCELLED' ORDER BY planned_at, trip_code")
            .param("slot", slotId)
            .query { rs, _ -> row(rs) }
            .list()

    /** A stockist's trips for slots starting between [from] and [until]. */
    fun forStockist(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
    ): List<TripRow> =
        jdbc
            .sql(
                """
                SELECT t.* FROM trips t JOIN delivery_slots s ON s.id = t.slot_id
                WHERE t.stockist_id = :stockist AND t.status <> 'CANCELLED' AND s.starts_at >= :from AND s.starts_at < :until
                ORDER BY s.starts_at, t.trip_code
                """.trimIndent(),
            ).param("stockist", stockistId.value)
            .param("from", Timestamp.from(from))
            .param("until", Timestamp.from(until))
            .query { rs, _ -> row(rs) }
            .list()

    /** The drops of a trip, in order. */
    fun drops(tripId: TripId): List<DropRow> {
        val parts =
            jdbc
                .sql(
                    """
                    SELECT p.drop_id, p.assignment_id, p.order_id FROM trip_drop_parts p JOIN trip_drops d ON d.id = p.drop_id
                    WHERE d.trip_id = :trip
                    """.trimIndent(),
                ).param("trip", tripId.value)
                .query { rs, _ ->
                    Triple(
                        rs.getObject("drop_id", UUID::class.java),
                        rs.getObject("assignment_id", UUID::class.java),
                        OrderId(rs.getObject("order_id", UUID::class.java)),
                    )
                }.list()
                .groupBy { it.first }
        return jdbc
            .sql("SELECT * FROM trip_drops WHERE trip_id = :trip ORDER BY sequence")
            .param("trip", tripId.value)
            .query { rs, _ ->
                val id = rs.getObject("id", UUID::class.java)
                val inDrop = parts[id].orEmpty()
                DropRow(
                    id,
                    tripId,
                    rs.getInt("sequence"),
                    rs.getString("drop_key"),
                    rs.getString("label"),
                    rs.getDouble("latitude"),
                    rs.getDouble("longitude"),
                    rs.getString("status"),
                    inDrop.map { it.second },
                    inDrop.map { it.third }.distinct(),
                )
            }.list()
    }

    /** The trips (not cancelled) holding parts of an order. */
    fun forOrder(orderId: OrderId): List<TripRow> =
        jdbc
            .sql(
                """
                SELECT DISTINCT t.* FROM trips t JOIN trip_drops d ON d.trip_id = t.id JOIN trip_drop_parts p ON p.drop_id = d.id
                WHERE p.order_id = :order AND t.status <> 'CANCELLED'
                """.trimIndent(),
            ).param("order", orderId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** The drop statuses of an order across its trips (not cancelled). */
    fun dropStatusesForOrder(orderId: OrderId): List<String> =
        jdbc
            .sql(
                """
                SELECT d.status FROM trip_drops d JOIN trip_drop_parts p ON p.drop_id = d.id JOIN trips t ON t.id = d.trip_id
                WHERE p.order_id = :order AND t.status <> 'CANCELLED'
                """.trimIndent(),
            ).param("order", orderId.value)
            .query { rs, _ -> rs.getString("status") }
            .list()

    /** Assignment IDs already on a trip that is not cancelled. */
    fun assignmentsOnTrips(slotId: UUID): Set<UUID> =
        jdbc
            .sql(
                """
                SELECT p.assignment_id FROM trip_drop_parts p JOIN trip_drops d ON d.id = p.drop_id JOIN trips t ON t.id = d.trip_id
                WHERE t.slot_id = :slot AND t.status <> 'CANCELLED'
                """.trimIndent(),
            ).param("slot", slotId)
            .query { rs, _ -> rs.getObject("assignment_id", UUID::class.java) }
            .list()
            .toSet()

    /** DSP-06: trips per carrier in a city since [since], not counting cancelled ones. */
    fun tripsPerCarrierSince(
        cityId: CityId,
        since: Instant,
    ): Map<String, Int> =
        jdbc
            .sql(
                """
                SELECT carrier_code, count(*) AS n FROM trips
                WHERE city_id = :city AND planned_at >= :since AND status <> 'CANCELLED' AND carrier_code IS NOT NULL
                GROUP BY carrier_code
                """.trimIndent(),
            ).param("city", cityId.value)
            .param("since", Timestamp.from(since))
            .query { rs, _ -> rs.getString("carrier_code") to rs.getInt("n") }
            .list()
            .toMap()

    /** Moves a trip to [status], stamping booking or pickup time. */
    fun updateStatus(
        id: TripId,
        status: TripStatus,
    ) {
        jdbc
            .sql(
                """
                UPDATE trips SET status = :status, updated_at = now(),
                    booked_at = CASE WHEN :status = 'BOOKED' THEN now() ELSE booked_at END,
                    picked_up_at = CASE WHEN :status = 'PICKED_UP' THEN now() ELSE picked_up_at END
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("status", status.name)
            .update()
    }

    /** Records the booked carrier and price (DLV-01 may change the carrier). */
    fun setBooking(
        id: TripId,
        carrierCode: String,
        pricePaise: Long?,
    ) {
        jdbc
            .sql("UPDATE trips SET carrier_code = :carrier, price_paise = :price, updated_at = now() WHERE id = :id")
            .param("id", id.value)
            .param("carrier", carrierCode)
            .param("price", pricePaise)
            .update()
    }

    /** Sets the status of the drops of a trip holding [orderIds] (all drops when null). */
    fun updateDrops(
        tripId: TripId,
        status: String,
        orderIds: Collection<OrderId>?,
    ) {
        val drops = drops(tripId).filter { d -> orderIds == null || d.orderIds.any { it in orderIds } }
        drops.forEach { d ->
            jdbc
                .sql("UPDATE trip_drops SET status = :status WHERE id = :id")
                .param("id", d.id)
                .param("status", status)
                .update()
        }
    }

    /** Removes a planned (unbooked) trip so the slot can be planned again. */
    fun cancel(id: TripId) = updateStatus(id, TripStatus.CANCELLED)

    private fun row(rs: ResultSet) =
        TripRow(
            id = TripId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            slotId = rs.getObject("slot_id", UUID::class.java),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            dropAreaId = AreaId(rs.getObject("drop_area_id", UUID::class.java)),
            carrierCode = rs.getString("carrier_code"),
            status = TripStatus.valueOf(rs.getString("status")),
            tripCode = rs.getString("trip_code"),
            quotePaise = rs.getObject("quote_paise") as Long?,
            pricePaise = rs.getObject("price_paise") as Long?,
            plannedAt = rs.getTimestamp("planned_at").toInstant(),
            bookedAt = rs.getTimestamp("booked_at")?.toInstant(),
            pickedUpAt = rs.getTimestamp("picked_up_at")?.toInstant(),
        )
}
