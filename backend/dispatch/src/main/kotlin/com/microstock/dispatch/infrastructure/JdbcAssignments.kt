// Database access for delivery slots and assignments. Module: dispatch (module 5).
// Rules: DSP-01 (capacity, monthly share, reliability inputs), DSP-03 (reassignment history).

package com.microstock.dispatch.infrastructure

import com.microstock.dispatch.api.PackingRecord
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** A delivery slot (same-day window of a date, or an express window). */
data class SlotRow(
    val id: UUID,
    val cityId: CityId,
    val date: LocalDate,
    val windowStart: LocalTime,
    val windowEnd: LocalTime,
    val kind: String,
    val startsAt: Instant,
    val planAt: Instant,
    val plannedAt: Instant?,
)

/** One assignment row: one part of an order at one stockist. */
data class AssignmentRow(
    val id: UUID,
    val cityId: CityId,
    val orderId: OrderId,
    val part: Int,
    val stockistId: StockistId,
    val slotId: UUID,
    val areaId: AreaId,
    val brandId: BrandId,
    val brandName: String,
    val channel: String,
    val orderCode: String,
    val orderValuePaise: Long,
    val dropKey: String,
    val dropLabel: String,
    val dropLatitude: Double,
    val dropLongitude: Double,
    val instructions: String?,
    val status: AssignmentStatus,
    val packDeadline: Instant,
    val scoreTotal: Double?,
    val scoreBreakdownJson: String,
    val assignedBy: String,
    val reason: String?,
    val packPhotoKey: String? = null,
    val packedAt: Instant? = null,
    val deadlineMissed: Boolean = false,
    val createdAt: Instant? = null,
)

/** One line of an assignment. */
data class AssignmentLineRow(
    val skuId: SkuId,
    val name: String,
    val packSize: String,
    val quantity: Int,
)

/** Slots and assignments. */
@Repository
class JdbcAssignments(
    private val jdbc: JdbcClient,
) {
    /** Finds or creates the slot for a city, date and window. */
    @Suppress("LongParameterList")
    fun slot(
        cityId: CityId,
        date: LocalDate,
        windowStart: LocalTime,
        windowEnd: LocalTime,
        kind: String,
        startsAt: Instant,
        planAt: Instant,
    ): SlotRow {
        jdbc
            .sql(
                """
                INSERT INTO delivery_slots (id, city_id, slot_date, window_start, window_end, kind, starts_at, plan_at)
                VALUES (:id, :cityId, :date, :start, :end, :kind, :startsAt, :planAt)
                ON CONFLICT (city_id, slot_date, window_start, window_end, kind) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("cityId", cityId.value)
            .param("date", date)
            .param("start", windowStart)
            .param("end", windowEnd)
            .param("kind", kind)
            .param("startsAt", Timestamp.from(startsAt))
            .param("planAt", Timestamp.from(planAt))
            .update()
        return jdbc
            .sql(
                """
                SELECT * FROM delivery_slots
                WHERE city_id = :cityId AND slot_date = :date AND window_start = :start AND window_end = :end AND kind = :kind
                """.trimIndent(),
            ).param("cityId", cityId.value)
            .param("date", date)
            .param("start", windowStart)
            .param("end", windowEnd)
            .param("kind", kind)
            .query { rs, _ -> slotRow(rs) }
            .single()
    }

    /** One slot, or null. */
    fun findSlot(id: UUID): SlotRow? =
        jdbc
            .sql("SELECT * FROM delivery_slots WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> slotRow(rs) }
            .optional()
            .orElse(null)

    /** A city's slots on [date], earliest first. */
    fun slotsOn(
        cityId: CityId,
        date: LocalDate,
    ): List<SlotRow> =
        jdbc
            .sql("SELECT * FROM delivery_slots WHERE city_id = :cityId AND slot_date = :date ORDER BY starts_at, kind")
            .param("cityId", cityId.value)
            .param("date", date)
            .query { rs, _ -> slotRow(rs) }
            .list()

    /** DSP-04: slots whose planning time has come and that were never planned. */
    fun slotsDueForPlanning(now: Instant): List<SlotRow> =
        jdbc
            .sql("SELECT * FROM delivery_slots WHERE planned_at IS NULL AND plan_at <= :now AND kind = 'SAME_DAY' ORDER BY plan_at")
            .param("now", Timestamp.from(now))
            .query { rs, _ -> slotRow(rs) }
            .list()

    /** Records that a slot's trips were planned. */
    fun markPlanned(
        slotId: UUID,
        at: Instant,
    ) {
        jdbc
            .sql("UPDATE delivery_slots SET planned_at = :at WHERE id = :id")
            .param("id", slotId)
            .param("at", Timestamp.from(at))
            .update()
    }

    /** Saves a new assignment with its lines. */
    @Suppress("LongMethod") // one INSERT with a parameter per column
    fun insert(
        row: AssignmentRow,
        lines: List<AssignmentLineRow>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO assignments (id, city_id, order_id, part, stockist_id, slot_id, area_id, brand_id, brand_name, channel,
                    order_code, order_value_paise, drop_key, drop_label, drop_latitude, drop_longitude, instructions, status,
                    pack_deadline, score_total, score_breakdown, assigned_by, reason)
                VALUES (:id, :cityId, :orderId, :part, :stockistId, :slotId, :areaId, :brandId, :brandName, :channel,
                    :orderCode, :value, :dropKey, :dropLabel, :lat, :lng, :instructions, :status,
                    :deadline, :scoreTotal, CAST(:breakdown AS jsonb), :assignedBy, :reason)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("orderId", row.orderId.value)
            .param("part", row.part)
            .param("stockistId", row.stockistId.value)
            .param("slotId", row.slotId)
            .param("areaId", row.areaId.value)
            .param("brandId", row.brandId.value)
            .param("brandName", row.brandName)
            .param("channel", row.channel)
            .param("orderCode", row.orderCode)
            .param("value", row.orderValuePaise)
            .param("dropKey", row.dropKey)
            .param("dropLabel", row.dropLabel)
            .param("lat", row.dropLatitude)
            .param("lng", row.dropLongitude)
            .param("instructions", row.instructions)
            .param("status", row.status.name)
            .param("deadline", Timestamp.from(row.packDeadline))
            .param("scoreTotal", row.scoreTotal)
            .param("breakdown", row.scoreBreakdownJson)
            .param("assignedBy", row.assignedBy)
            .param("reason", row.reason)
            .update()
        lines.forEach { l ->
            jdbc
                .sql(
                    """
                    INSERT INTO assignment_lines (assignment_id, city_id, sku_id, name, pack_size, quantity)
                    VALUES (:id, :cityId, :sku, :name, :packSize, :qty)
                    """.trimIndent(),
                ).param("id", row.id)
                .param("cityId", row.cityId.value)
                .param("sku", l.skuId.value)
                .param("name", l.name)
                .param("packSize", l.packSize)
                .param("qty", l.quantity)
                .update()
        }
    }

    /** One assignment, or null; [forUpdate] locks it. */
    fun find(
        id: UUID,
        forUpdate: Boolean = false,
    ): AssignmentRow? =
        jdbc
            .sql("SELECT * FROM assignments WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** The live assignments of an order (one per part), locked when [forUpdate]. */
    fun liveForOrder(
        orderId: OrderId,
        forUpdate: Boolean = false,
    ): List<AssignmentRow> =
        jdbc
            .sql(
                "SELECT * FROM assignments WHERE order_id = :id " +
                    "AND status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED', 'FAILED') ORDER BY part" +
                    if (forUpdate) " FOR UPDATE" else "",
            ).param("id", orderId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** Every assignment of an order, oldest first (history of choices and moves). */
    fun historyForOrder(orderId: OrderId): List<AssignmentRow> =
        jdbc
            .sql("SELECT * FROM assignments WHERE order_id = :id ORDER BY created_at, part")
            .param("id", orderId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** The lines of an assignment. */
    fun lines(id: UUID): List<AssignmentLineRow> =
        jdbc
            .sql("SELECT * FROM assignment_lines WHERE assignment_id = :id ORDER BY name")
            .param("id", id)
            .query { rs, _ ->
                AssignmentLineRow(
                    SkuId(rs.getObject("sku_id", UUID::class.java)),
                    rs.getString("name"),
                    rs.getString("pack_size"),
                    rs.getInt("quantity"),
                )
            }.list()

    /** A stockist's assignments in the given statuses for slots starting between [from] and [until]. */
    fun forStockist(
        stockistId: StockistId,
        statuses: Collection<AssignmentStatus>,
        from: Instant,
        until: Instant,
    ): List<AssignmentRow> =
        jdbc
            .sql(
                """
                SELECT a.* FROM assignments a JOIN delivery_slots s ON s.id = a.slot_id
                WHERE a.stockist_id = :stockist AND a.status IN (:statuses) AND s.starts_at >= :from AND s.starts_at < :until
                ORDER BY a.pack_deadline, a.order_code
                """.trimIndent(),
            ).param("stockist", stockistId.value)
            .param("statuses", statuses.map { it.name })
            .param("from", Timestamp.from(from))
            .param("until", Timestamp.from(until))
            .query { rs, _ -> row(rs) }
            .list()

    /** Live assignments in a slot (any stockist). */
    fun liveInSlot(slotId: UUID): List<AssignmentRow> =
        jdbc
            .sql(
                """
                SELECT * FROM assignments
                WHERE slot_id = :slot AND status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED', 'FAILED')
                ORDER BY order_code
                """.trimIndent(),
            ).param("slot", slotId)
            .query { rs, _ -> row(rs) }
            .list()

    /** DSP-01 capacity: orders a stockist already has in a slot (provisional, assigned or packed). */
    fun countInSlot(
        stockistId: StockistId,
        slotId: UUID,
    ): Int =
        jdbc
            .sql(
                """
                SELECT count(DISTINCT order_id) FROM assignments
                WHERE stockist_id = :stockist AND slot_id = :slot AND status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED')
                """.trimIndent(),
            ).param("stockist", stockistId.value)
            .param("slot", slotId)
            .query(Int::class.java)
            .single()

    /** DSP-01 fair rotation: orders per stockist in an area since [since] (cancelled and moved ones excluded). */
    fun monthlyOrdersByStockist(
        areaId: AreaId,
        since: Instant,
    ): Map<StockistId, Int> =
        jdbc
            .sql(
                """
                SELECT stockist_id, count(DISTINCT order_id) AS n FROM assignments
                WHERE area_id = :area AND created_at >= :since AND status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED')
                GROUP BY stockist_id
                """.trimIndent(),
            ).param("area", areaId.value)
            .param("since", Timestamp.from(since))
            .query { rs, _ -> StockistId(rs.getObject("stockist_id", UUID::class.java)) to rs.getInt("n") }
            .list()
            .toMap()

    /**
     * DSP-01 reliability: of the stockist's assignments whose pack deadline has passed, the share packed
     * on time, in basis points; null when none has passed yet.
     */
    fun onTimeBps(
        stockistId: StockistId,
        now: Instant,
    ): Int? =
        jdbc
            .sql(
                """
                SELECT count(*) AS due,
                       count(*) FILTER (WHERE packed_at IS NOT NULL AND packed_at <= pack_deadline) AS on_time
                FROM assignments
                WHERE stockist_id = :stockist AND pack_deadline < :now
                  AND (status IN ('ASSIGNED', 'PACKED') OR (status = 'REASSIGNED' AND deadline_missed))
                """.trimIndent(),
            ).param("stockist", stockistId.value)
            .param("now", Timestamp.from(now))
            .query { rs, _ -> rs.getInt("due") to rs.getInt("on_time") }
            .single()
            .let { (due, onTime) -> if (due == 0) null else onTime * FULL_BPS / due }

    /** PAY-05: parts packed in a period, and on-time packing (as in [onTimeBps]) over deadlines in it. */
    fun packingRecord(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
        now: Instant,
    ): PackingRecord =
        jdbc
            .sql(
                """
                SELECT count(*) FILTER (WHERE packed_at >= :from AND packed_at < :until) AS packed,
                       count(*) FILTER (WHERE in_period) AS due,
                       count(*) FILTER (WHERE in_period AND packed_at <= pack_deadline) AS on_time
                FROM (SELECT *, pack_deadline >= :from AND pack_deadline < :until AND pack_deadline < :now
                             AND (status IN ('ASSIGNED', 'PACKED') OR (status = 'REASSIGNED' AND deadline_missed)) AS in_period
                      FROM assignments WHERE stockist_id = :stockist) a
                """.trimIndent(),
            ).param("stockist", stockistId.value)
            .param("from", Timestamp.from(from))
            .param("until", Timestamp.from(until))
            .param("now", Timestamp.from(now))
            .query { rs, _ -> PackingRecord(rs.getInt("packed"), rs.getInt("due"), rs.getInt("on_time")) }
            .single()

    /** DSP-03: assigned (paid, not packed) parts whose pack deadline passed before [now]. */
    fun missedDeadlines(now: Instant): List<AssignmentRow> =
        jdbc
            .sql(
                """
                SELECT * FROM assignments
                WHERE status = 'ASSIGNED' AND pack_deadline < :now AND NOT deadline_missed
                ORDER BY pack_deadline
                """.trimIndent(),
            ).param("now", Timestamp.from(now))
            .query { rs, _ -> row(rs) }
            .list()

    /** Live assignments of a stockist that are not packed yet (provisional or assigned). */
    fun openForStockist(stockistId: StockistId): List<AssignmentRow> =
        jdbc
            .sql("SELECT * FROM assignments WHERE stockist_id = :id AND status IN ('PROVISIONAL', 'ASSIGNED') ORDER BY pack_deadline")
            .param("id", stockistId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** Moves an assignment to [status] with a reason. */
    fun updateStatus(
        id: UUID,
        status: AssignmentStatus,
        reason: String?,
    ) {
        jdbc
            .sql("UPDATE assignments SET status = :status, reason = coalesce(:reason, reason), updated_at = now() WHERE id = :id")
            .param("id", id)
            .param("status", status.name)
            .param("reason", reason)
            .update()
    }

    /** Marks a part packed with its pack photo. */
    fun markPacked(
        id: UUID,
        photoKey: String,
        at: Instant,
    ) {
        jdbc
            .sql("UPDATE assignments SET status = 'PACKED', pack_photo_key = :photo, packed_at = :at, updated_at = now() WHERE id = :id")
            .param("id", id)
            .param("photo", photoKey)
            .param("at", Timestamp.from(at))
            .update()
    }

    /** DSP-03: records that the pack deadline passed without a pack (counts against on-time packing). */
    fun markDeadlineMissed(id: UUID) {
        jdbc.sql("UPDATE assignments SET deadline_missed = true, updated_at = now() WHERE id = :id").param("id", id).update()
    }

    /** Moves a live assignment to another slot (customer rescheduled). */
    fun moveToSlot(
        id: UUID,
        slotId: UUID,
        packDeadline: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE assignments SET slot_id = :slot, pack_deadline = :deadline, deadline_missed = false, updated_at = now()
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("slot", slotId)
            .param("deadline", Timestamp.from(packDeadline))
            .update()
    }

    private fun slotRow(rs: ResultSet) =
        SlotRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            date = rs.getObject("slot_date", LocalDate::class.java),
            windowStart = rs.getObject("window_start", LocalTime::class.java),
            windowEnd = rs.getObject("window_end", LocalTime::class.java),
            kind = rs.getString("kind"),
            startsAt = rs.getTimestamp("starts_at").toInstant(),
            planAt = rs.getTimestamp("plan_at").toInstant(),
            plannedAt = rs.getTimestamp("planned_at")?.toInstant(),
        )

    private fun row(rs: ResultSet) =
        AssignmentRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            orderId = OrderId(rs.getObject("order_id", UUID::class.java)),
            part = rs.getInt("part"),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            slotId = rs.getObject("slot_id", UUID::class.java),
            areaId = AreaId(rs.getObject("area_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            brandName = rs.getString("brand_name"),
            channel = rs.getString("channel"),
            orderCode = rs.getString("order_code"),
            orderValuePaise = rs.getLong("order_value_paise"),
            dropKey = rs.getString("drop_key"),
            dropLabel = rs.getString("drop_label"),
            dropLatitude = rs.getDouble("drop_latitude"),
            dropLongitude = rs.getDouble("drop_longitude"),
            instructions = rs.getString("instructions"),
            status = AssignmentStatus.valueOf(rs.getString("status")),
            packDeadline = rs.getTimestamp("pack_deadline").toInstant(),
            scoreTotal = rs.getObject("score_total") as Double?,
            scoreBreakdownJson = rs.getString("score_breakdown"),
            assignedBy = rs.getString("assigned_by"),
            reason = rs.getString("reason"),
            packPhotoKey = rs.getString("pack_photo_key"),
            packedAt = rs.getTimestamp("packed_at")?.toInstant(),
            deadlineMissed = rs.getBoolean("deadline_missed"),
            createdAt = rs.getTimestamp("created_at")?.toInstant(),
        )

    private companion object {
        const val FULL_BPS = 10_000
    }
}
