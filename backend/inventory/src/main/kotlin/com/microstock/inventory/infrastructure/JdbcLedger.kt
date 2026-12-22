// Database access for stock batches and the append-only movement ledger. Module: inventory (module 3).
// Rules: INV-01 (on hand only changes through movements; a trigger keeps the batch totals), INV-04 (row
// locks for reservations), IDN-03 (brand and stockist filters on every list).

package com.microstock.inventory.infrastructure

import com.microstock.inventory.domain.BEFORE_PERIOD
import com.microstock.inventory.domain.BatchStock
import com.microstock.inventory.domain.MovementType
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** How much a batch's on-hand stock changed on one day (day 0 = first day of the period asked for). */
data class DailyChange(
    val batchId: StockBatchId,
    val brandId: BrandId,
    val stockistId: StockistId,
    val dayIndex: Int,
    val units: Int,
)

/** A batch row. [onHand] and [reserved] are the trigger-maintained ledger sums (INV-01). */
data class BatchRow(
    val id: StockBatchId,
    val cityId: CityId,
    val brandId: BrandId,
    val skuId: SkuId,
    val stockistId: StockistId,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val onHand: Int,
    val reserved: Int,
    val nearExpiryFlaggedAt: Instant?,
) {
    /** The allocator's view of this batch. */
    fun stock() = BatchStock(id.value, batchNumber, expiryDate, onHand, reserved)
}

/**
 * One ledger entry to append.
 *
 * @property onHandDelta change to the shelf quantity
 * @property reservedDelta change to the quantity held for checkouts
 * @property reason why (INV-01); shown in the brand's and ops' stock history
 * @property photoKey photo of physical moves (INV-01)
 * @property referenceType what caused it, e.g. `InboundNote`, `Reservation`, `StockCount`
 */
data class NewMovement(
    val batch: BatchRow,
    val type: MovementType,
    val onHandDelta: Int,
    val reservedDelta: Int = 0,
    val reason: String,
    val actor: String,
    val photoKey: String? = null,
    val referenceType: String? = null,
    val referenceId: UUID? = null,
)

/** A movement as stored. */
data class MovementRow(
    val id: UUID,
    val batchId: StockBatchId,
    val type: MovementType,
    val onHandDelta: Int,
    val reservedDelta: Int,
    val reason: String,
    val actor: String,
    val photoKey: String?,
    val occurredAt: Instant,
)

/** Batches and movements. */
@Repository
class JdbcLedger(
    private val jdbc: JdbcClient,
) {
    /** One batch, or null. */
    fun find(id: StockBatchId): BatchRow? =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> batch(rs) }
            .optional()
            .orElse(null)

    /**
     * Finds the batch for this stockist, SKU, batch number and expiry, creating an empty one if new.
     * Its quantities start at zero; only movements change them (INV-01).
     */
    fun findOrCreate(
        cityId: CityId,
        brandId: BrandId,
        skuId: SkuId,
        stockistId: StockistId,
        batchNumber: String,
        expiryDate: LocalDate,
    ): BatchRow {
        jdbc
            .sql(
                """
                INSERT INTO stock_batches (id, city_id, brand_id, sku_id, stockist_id, batch_number, expiry_date)
                VALUES (:id, :cityId, :brandId, :skuId, :stockistId, :batch, :expiry)
                ON CONFLICT (stockist_id, sku_id, batch_number, expiry_date) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("cityId", cityId.value)
            .param("brandId", brandId.value)
            .param("skuId", skuId.value)
            .param("stockistId", stockistId.value)
            .param("batch", batchNumber)
            .param("expiry", expiryDate)
            .update()
        return jdbc
            .sql(
                """
                SELECT * FROM stock_batches
                WHERE stockist_id = :stockistId AND sku_id = :skuId AND batch_number = :batch AND expiry_date = :expiry
                """.trimIndent(),
            ).param("stockistId", stockistId.value)
            .param("skuId", skuId.value)
            .param("batch", batchNumber)
            .param("expiry", expiryDate)
            .query { rs, _ -> batch(rs) }
            .single()
    }

    /**
     * INV-04: the batches of [skuIds] at one stockist, locked FOR UPDATE until the transaction ends, so
     * two checkouts for the last unit run one after the other and the second sees the first's hold.
     * Rows are locked in ID order so concurrent reservations never deadlock.
     */
    fun lockForStockist(
        stockistId: StockistId,
        skuIds: Collection<SkuId>,
    ): List<BatchRow> =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE stockist_id = :stockistId AND sku_id IN (:skus) ORDER BY id FOR UPDATE")
            .param("stockistId", stockistId.value)
            .param("skus", skuIds.map { it.value })
            .query { rs, _ -> batch(rs) }
            .list()

    /** Locks one batch FOR UPDATE and returns its current totals. */
    fun lock(id: StockBatchId): BatchRow? =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE id = :id FOR UPDATE")
            .param("id", id.value)
            .query { rs, _ -> batch(rs) }
            .optional()
            .orElse(null)

    /** Batches of one SKU, optionally at one stockist. */
    fun forSku(
        skuId: SkuId,
        stockistId: StockistId? = null,
    ): List<BatchRow> =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE sku_id = :skuId AND (:stockist::uuid IS NULL OR stockist_id = :stockist)")
            .param("skuId", skuId.value)
            .param("stockist", stockistId?.value)
            .query { rs, _ -> batch(rs) }
            .list()

    /** IDN-03: one brand's batches that still hold or reserve stock. */
    fun forBrand(brandId: BrandId): List<BatchRow> =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE brand_id = :brandId AND (on_hand > 0 OR reserved > 0) ORDER BY expiry_date")
            .param("brandId", brandId.value)
            .query { rs, _ -> batch(rs) }
            .list()

    /** IDN-03: one stockist's batches that still hold stock, earliest expiry first. */
    fun forStockist(stockistId: StockistId): List<BatchRow> =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE stockist_id = :stockistId AND on_hand > 0 ORDER BY sku_id, expiry_date")
            .param("stockistId", stockistId.value)
            .query { rs, _ -> batch(rs) }
            .list()

    /** Batches holding stock that haven't been flagged near-expiry yet (INV-07), earliest expiry first. */
    fun unflaggedWithStock(): List<BatchRow> =
        jdbc
            .sql("SELECT * FROM stock_batches WHERE on_hand > 0 AND near_expiry_flagged_at IS NULL ORDER BY expiry_date")
            .query { rs, _ -> batch(rs) }
            .list()

    /** Marks a batch as flagged `BatchNearExpiry` so the event goes out once. */
    fun markNearExpiryFlagged(id: StockBatchId) {
        jdbc.sql("UPDATE stock_batches SET near_expiry_flagged_at = now() WHERE id = :id").param("id", id.value).update()
    }

    /** INV-01: appends a movement; the database trigger moves the batch totals by its deltas. */
    fun append(movement: NewMovement): UUID {
        val id = UuidV7.next()
        jdbc
            .sql(
                """
                INSERT INTO stock_movements (id, city_id, batch_id, movement_type, on_hand_delta, reserved_delta, reason, actor,
                                             photo_key, reference_type, reference_id)
                VALUES (:id, :cityId, :batchId, :type, :onHand, :reserved, :reason, :actor, :photo, :refType, :refId)
                """.trimIndent(),
            ).param("id", id)
            .param("cityId", movement.batch.cityId.value)
            .param("batchId", movement.batch.id.value)
            .param("type", movement.type.name)
            .param("onHand", movement.onHandDelta)
            .param("reserved", movement.reservedDelta)
            .param("reason", movement.reason)
            .param("actor", movement.actor)
            .param("photo", movement.photoKey)
            .param("refType", movement.referenceType)
            .param("refId", movement.referenceId)
            .update()
        return id
    }

    /** A batch's movements, newest first. */
    fun movements(batchId: StockBatchId): List<MovementRow> =
        jdbc
            .sql("SELECT * FROM stock_movements WHERE batch_id = :id ORDER BY occurred_at DESC, id DESC")
            .param("id", batchId.value)
            .query { rs, _ ->
                MovementRow(
                    rs.getObject("id", UUID::class.java),
                    StockBatchId(rs.getObject("batch_id", UUID::class.java)),
                    MovementType.valueOf(rs.getString("movement_type")),
                    rs.getInt("on_hand_delta"),
                    rs.getInt("reserved_delta"),
                    rs.getString("reason"),
                    rs.getString("actor"),
                    rs.getString("photo_key"),
                    rs.getTimestamp("occurred_at").toInstant(),
                )
            }.list()

    /**
     * On-hand changes per batch and city day before [until], with everything before [from] summed under
     * [BEFORE_PERIOD]; day 0 is [from]. Used to count storage days (PAY-02, PAY-05).
     */
    fun dailyChanges(
        cityId: CityId,
        zone: ZoneId,
        from: LocalDate,
        until: LocalDate,
    ): List<DailyChange> =
        jdbc
            .sql(
                """
                SELECT b.id, b.brand_id, b.stockist_id,
                       greatest((m.occurred_at AT TIME ZONE :zone)::date - :from::date, $BEFORE_PERIOD) AS day_index,
                       sum(m.on_hand_delta) AS units
                FROM stock_movements m JOIN stock_batches b ON b.id = m.batch_id
                WHERE b.city_id = :cityId AND m.on_hand_delta <> 0 AND (m.occurred_at AT TIME ZONE :zone)::date < :until::date
                GROUP BY 1, 2, 3, 4
                """.trimIndent(),
            ).param("cityId", cityId.value)
            .param("zone", zone.id)
            .param("from", from.toString())
            .param("until", until.toString())
            .query { rs, _ ->
                DailyChange(
                    StockBatchId(rs.getObject("id", UUID::class.java)),
                    BrandId(rs.getObject("brand_id", UUID::class.java)),
                    StockistId(rs.getObject("stockist_id", UUID::class.java)),
                    rs.getInt("day_index"),
                    rs.getInt("units"),
                )
            }.list()

    /** INV-01 check: batches whose stored totals differ from the sum of their movements (should be none). */
    fun batchesOutOfStepWithLedger(): List<StockBatchId> =
        jdbc
            .sql(
                """
                SELECT b.id FROM stock_batches b
                LEFT JOIN (SELECT batch_id, sum(on_hand_delta) AS on_hand, sum(reserved_delta) AS reserved
                           FROM stock_movements GROUP BY batch_id) m ON m.batch_id = b.id
                WHERE b.on_hand <> COALESCE(m.on_hand, 0) OR b.reserved <> COALESCE(m.reserved, 0)
                """.trimIndent(),
            ).query { rs, _ -> StockBatchId(rs.getObject("id", UUID::class.java)) }
            .list()

    private fun batch(rs: ResultSet) =
        BatchRow(
            id = StockBatchId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            skuId = SkuId(rs.getObject("sku_id", UUID::class.java)),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            batchNumber = rs.getString("batch_number"),
            expiryDate = rs.getObject("expiry_date", LocalDate::class.java),
            onHand = rs.getInt("on_hand"),
            reserved = rs.getInt("reserved"),
            nearExpiryFlaggedAt = rs.getTimestamp("near_expiry_flagged_at")?.toInstant(),
        )
}
