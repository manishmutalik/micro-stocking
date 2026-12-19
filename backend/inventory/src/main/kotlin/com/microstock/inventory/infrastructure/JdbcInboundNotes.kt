// Database access for inbound notes and their labelled cartons. Module: inventory (module 3).
// Rules: IDN-03 (lists are filtered by brand or stockist).

package com.microstock.inventory.infrastructure

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Life cycle of an inbound note. */
enum class NoteStatus { EXPECTED, RECEIVED, RECEIVED_WITH_ISSUES, CANCELLED }

/** What happened to one carton at receiving. */
enum class CartonStatus { EXPECTED, RECEIVED, REFUSED, MISSING }

/** An inbound note row. */
data class NoteRow(
    val id: UUID,
    val cityId: CityId,
    val brandId: BrandId,
    val stockistId: StockistId,
    val status: NoteStatus,
    val createdBy: String,
    val shelfPhotoKey: String?,
    val receivedAt: Instant?,
    val createdAt: Instant,
)

/** A carton row; the `received*` fields are filled at receiving. */
data class CartonRow(
    val id: UUID,
    val noteId: UUID,
    val skuId: SkuId,
    val labelCode: String,
    val position: Int,
    val expectedUnits: Int,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val status: CartonStatus,
    val receivedUnits: Int? = null,
    val damagedUnits: Int? = null,
    val receivedBatch: String? = null,
    val receivedExpiry: LocalDate? = null,
    val issue: String? = null,
)

/** Inbound notes and cartons. */
@Repository
class JdbcInboundNotes(
    private val jdbc: JdbcClient,
) {
    /** Saves a new note with its cartons. */
    fun insert(
        note: NoteRow,
        cartons: List<CartonRow>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO inbound_notes (id, city_id, brand_id, stockist_id, status, created_by)
                VALUES (:id, :cityId, :brandId, :stockistId, :status, :createdBy)
                """.trimIndent(),
            ).param("id", note.id)
            .param("cityId", note.cityId.value)
            .param("brandId", note.brandId.value)
            .param("stockistId", note.stockistId.value)
            .param("status", note.status.name)
            .param("createdBy", note.createdBy)
            .update()
        cartons.forEach { c ->
            jdbc
                .sql(
                    """
                    INSERT INTO inbound_cartons (id, city_id, note_id, sku_id, label_code, position, expected_units,
                                                 batch_number, expiry_date, status)
                    VALUES (:id, :cityId, :noteId, :skuId, :label, :position, :units, :batch, :expiry, 'EXPECTED')
                    """.trimIndent(),
                ).param("id", c.id)
                .param("cityId", note.cityId.value)
                .param("noteId", note.id)
                .param("skuId", c.skuId.value)
                .param("label", c.labelCode)
                .param("position", c.position)
                .param("units", c.expectedUnits)
                .param("batch", c.batchNumber)
                .param("expiry", c.expiryDate)
                .update()
        }
    }

    /** One note, or null; [forUpdate] locks it so it is received only once. */
    fun find(
        id: UUID,
        forUpdate: Boolean = false,
    ): NoteRow? =
        jdbc
            .sql("SELECT * FROM inbound_notes WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id)
            .query { rs, _ -> note(rs) }
            .optional()
            .orElse(null)

    /** IDN-03: one brand's notes, newest first. */
    fun forBrand(brandId: BrandId): List<NoteRow> =
        jdbc
            .sql("SELECT * FROM inbound_notes WHERE brand_id = :id ORDER BY created_at DESC LIMIT 100")
            .param("id", brandId.value)
            .query { rs, _ -> note(rs) }
            .list()

    /** IDN-03: one stockist's notes in [statuses], oldest first (the next delivery on top). */
    fun forStockist(
        stockistId: StockistId,
        statuses: Collection<NoteStatus>,
    ): List<NoteRow> =
        jdbc
            .sql("SELECT * FROM inbound_notes WHERE stockist_id = :id AND status IN (:statuses) ORDER BY created_at LIMIT 100")
            .param("id", stockistId.value)
            .param("statuses", statuses.map { it.name })
            .query { rs, _ -> note(rs) }
            .list()

    /** The cartons of the given notes, in label order. */
    fun cartons(noteIds: Collection<UUID>): List<CartonRow> {
        if (noteIds.isEmpty()) return emptyList()
        return jdbc
            .sql("SELECT * FROM inbound_cartons WHERE note_id IN (:ids) ORDER BY note_id, position")
            .param("ids", noteIds)
            .query { rs, _ -> carton(rs) }
            .list()
    }

    /** Records what the stockist found for one carton. */
    fun recordCarton(carton: CartonRow) {
        jdbc
            .sql(
                """
                UPDATE inbound_cartons SET status = :status, received_units = :units, damaged_units = :damaged,
                       received_batch = :batch, received_expiry = :expiry, issue = :issue
                WHERE id = :id
                """.trimIndent(),
            ).param("id", carton.id)
            .param("status", carton.status.name)
            .param("units", carton.receivedUnits)
            .param("damaged", carton.damagedUnits)
            .param("batch", carton.receivedBatch)
            .param("expiry", carton.receivedExpiry)
            .param("issue", carton.issue)
            .update()
    }

    /** Closes a note as received. */
    fun markReceived(
        id: UUID,
        status: NoteStatus,
        photoKey: String,
        receivedBy: String,
    ) {
        jdbc
            .sql(
                """
                UPDATE inbound_notes SET status = :status, shelf_photo_key = :photo, received_by = :by, received_at = now()
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("status", status.name)
            .param("photo", photoKey)
            .param("by", receivedBy)
            .update()
    }

    /** Cancels a note that has not been received. */
    fun cancel(id: UUID) {
        jdbc.sql("UPDATE inbound_notes SET status = 'CANCELLED' WHERE id = :id AND status = 'EXPECTED'").param("id", id).update()
    }

    private fun note(rs: ResultSet) =
        NoteRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            status = NoteStatus.valueOf(rs.getString("status")),
            createdBy = rs.getString("created_by"),
            shelfPhotoKey = rs.getString("shelf_photo_key"),
            receivedAt = rs.getTimestamp("received_at")?.toInstant(),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )

    private fun carton(rs: ResultSet) =
        CartonRow(
            id = rs.getObject("id", UUID::class.java),
            noteId = rs.getObject("note_id", UUID::class.java),
            skuId = SkuId(rs.getObject("sku_id", UUID::class.java)),
            labelCode = rs.getString("label_code"),
            position = rs.getInt("position"),
            expectedUnits = rs.getInt("expected_units"),
            batchNumber = rs.getString("batch_number"),
            expiryDate = rs.getObject("expiry_date", LocalDate::class.java),
            status = CartonStatus.valueOf(rs.getString("status")),
            receivedUnits = rs.getObject("received_units") as Int?,
            damagedUnits = rs.getObject("damaged_units") as Int?,
            receivedBatch = rs.getString("received_batch"),
            receivedExpiry = rs.getObject("received_expiry", LocalDate::class.java),
            issue = rs.getString("issue"),
        )
}
