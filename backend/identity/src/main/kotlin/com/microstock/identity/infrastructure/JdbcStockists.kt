// Database access for stockist profiles and their verification documents.
// Module: identity (module 1). Rules: IDN-02 (checks), IDN-04 (documents stored encrypted).

package com.microstock.identity.infrastructure

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.domain.CheckStatus
import com.microstock.identity.domain.PhoneNumber
import com.microstock.shared.api.crypto.EncryptedDocument
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** A stockist profile (an application until approved). */
data class StockistRow(
    val id: StockistId,
    val cityId: CityId,
    val areaId: AreaId,
    val userId: UserId?,
    val displayName: String,
    val phone: PhoneNumber,
    val address: String,
    val location: GeoPoint,
    val storagePoint: String?,
    val preferredLanguage: String,
    val status: StockistStatus,
    val statusReason: String?,
    val appliedAt: Instant,
    val approvedAt: Instant?,
)

/** Metadata of one verification document (never the content). */
data class DocumentRow(
    val check: StockistCheck,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Int,
    val status: CheckStatus,
    val reviewNote: String?,
    val reviewedBy: String?,
    val reviewedAt: Instant?,
    val uploadedAt: Instant,
)

/** A document's encrypted content plus what is needed to serve it. */
data class StoredDocument(
    val fileName: String,
    val contentType: String,
    val encrypted: EncryptedDocument,
)

/** Stockist profiles and documents. Queries always name the stockist (IDN-03 scoping happens above). */
@Repository
class JdbcStockists(
    private val jdbc: JdbcClient,
) {
    private val selectProfile =
        """
        SELECT id, city_id, area_id, user_id, display_name, phone, address, storage_point, preferred_language,
               status, status_reason, applied_at, approved_at,
               ST_Y(location::geometry) AS lat, ST_X(location::geometry) AS lng
        FROM stockist_profiles
        """.trimIndent()

    /** One profile, or null. */
    fun find(id: StockistId): StockistRow? =
        jdbc
            .sql("$selectProfile WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> profile(rs) }
            .optional()
            .orElse(null)

    /** Locks one profile for a status change. */
    fun findForUpdate(id: StockistId): StockistRow? =
        jdbc
            .sql("$selectProfile WHERE id = :id FOR UPDATE")
            .param("id", id.value)
            .query { rs, _ -> profile(rs) }
            .optional()
            .orElse(null)

    /** The profile registered with [phone] (seed stockists and applicants), or null. */
    fun findByPhone(phone: PhoneNumber): StockistRow? =
        jdbc
            .sql("$selectProfile WHERE phone = :phone")
            .param("phone", phone.value)
            .query { rs, _ -> profile(rs) }
            .optional()
            .orElse(null)

    /** Profiles in [statuses], oldest application first (the ops approvals queue). */
    fun listByStatus(statuses: Collection<StockistStatus>): List<StockistRow> =
        jdbc
            .sql("$selectProfile WHERE status IN (:statuses) ORDER BY applied_at, id")
            .param("statuses", statuses.map { it.name })
            .query { rs, _ -> profile(rs) }
            .list()

    /** Stores a new application. */
    fun insert(row: StockistRow) {
        jdbc
            .sql(
                """
                INSERT INTO stockist_profiles (id, city_id, area_id, user_id, display_name, phone, address, location,
                                               storage_point, preferred_language, status, applied_at)
                VALUES (:id, :cityId, :areaId, :userId, :name, :phone, :address, ST_GeogFromText(:point),
                        :storagePoint, :language, :status, :appliedAt)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("areaId", row.areaId.value)
            .param("userId", row.userId?.value)
            .param("name", row.displayName)
            .param("phone", row.phone.value)
            .param("address", row.address)
            .param("point", row.location.toWkt())
            .param("storagePoint", row.storagePoint)
            .param("language", row.preferredLanguage)
            .param("status", row.status.name)
            .param("appliedAt", Timestamp.from(row.appliedAt))
            .update()
    }

    /** Links a profile created before its owner signed in (seed data) to their user. */
    fun linkUser(
        id: StockistId,
        userId: UserId,
    ) {
        jdbc
            .sql("UPDATE stockist_profiles SET user_id = :userId WHERE id = :id AND user_id IS NULL")
            .param("id", id.value)
            .param("userId", userId.value)
            .update()
    }

    /** Changes the status, with the reason shown to the stockist. */
    fun updateStatus(
        id: StockistId,
        status: StockistStatus,
        reason: String?,
        approvedAt: Instant?,
    ) {
        jdbc
            .sql(
                """
                UPDATE stockist_profiles
                SET status = :status, status_reason = :reason, approved_at = COALESCE(:approvedAt, approved_at)
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("status", status.name)
            .param("reason", reason)
            .param("approvedAt", approvedAt?.let(Timestamp::from))
            .update()
    }

    /** Document metadata of one stockist. */
    fun documents(id: StockistId): List<DocumentRow> =
        jdbc
            .sql(
                """
                SELECT check_type, file_name, content_type, size_bytes, status, review_note, reviewed_by, reviewed_at, uploaded_at
                FROM stockist_documents WHERE stockist_id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .query { rs, _ ->
                DocumentRow(
                    check = StockistCheck.valueOf(rs.getString("check_type")),
                    fileName = rs.getString("file_name"),
                    contentType = rs.getString("content_type"),
                    sizeBytes = rs.getInt("size_bytes"),
                    status = CheckStatus.valueOf(rs.getString("status")),
                    reviewNote = rs.getString("review_note"),
                    reviewedBy = rs.getString("reviewed_by"),
                    reviewedAt = rs.getTimestamp("reviewed_at")?.toInstant(),
                    uploadedAt = rs.getTimestamp("uploaded_at").toInstant(),
                )
            }.list()

    /**
     * Stores (or replaces) the document for one check. A new upload always goes back to review,
     * so ops never approve a document they haven't seen.
     */
    fun upsertDocument(
        stockist: StockistRow,
        check: StockistCheck,
        fileName: String,
        contentType: String,
        sizeBytes: Int,
        encrypted: EncryptedDocument,
        status: CheckStatus = CheckStatus.PENDING,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO stockist_documents (id, city_id, stockist_id, check_type, file_name, content_type, size_bytes,
                                                ciphertext, iv, key_version, status)
                VALUES (:id, :cityId, :stockistId, :check, :fileName, :contentType, :size, :ciphertext, :iv, :keyVersion, :status)
                ON CONFLICT (stockist_id, check_type) DO UPDATE SET
                    file_name = excluded.file_name, content_type = excluded.content_type, size_bytes = excluded.size_bytes,
                    ciphertext = excluded.ciphertext, iv = excluded.iv, key_version = excluded.key_version,
                    status = excluded.status, review_note = NULL, reviewed_by = NULL, reviewed_at = NULL, uploaded_at = now()
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", stockist.cityId.value)
            .param("stockistId", stockist.id.value)
            .param("check", check.name)
            .param("fileName", fileName)
            .param("contentType", contentType)
            .param("size", sizeBytes)
            .param("ciphertext", encrypted.ciphertext)
            .param("iv", encrypted.iv)
            .param("keyVersion", encrypted.keyVersion)
            .param("status", status.name)
            .update()
    }

    /** Records ops' decision on one check. @return false if no document exists for that check */
    fun reviewDocument(
        id: StockistId,
        check: StockistCheck,
        status: CheckStatus,
        note: String?,
        reviewer: String,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                UPDATE stockist_documents SET status = :status, review_note = :note, reviewed_by = :reviewer, reviewed_at = :at
                WHERE stockist_id = :id AND check_type = :check
                """.trimIndent(),
            ).param("id", id.value)
            .param("check", check.name)
            .param("status", status.name)
            .param("note", note)
            .param("reviewer", reviewer)
            .param("at", Timestamp.from(at))
            .update() == 1

    /** The encrypted content of one document, or null. */
    fun documentContent(
        id: StockistId,
        check: StockistCheck,
    ): StoredDocument? =
        jdbc
            .sql(
                """
                SELECT file_name, content_type, ciphertext, iv, key_version FROM stockist_documents
                WHERE stockist_id = :id AND check_type = :check
                """.trimIndent(),
            ).param("id", id.value)
            .param("check", check.name)
            .query { rs, _ ->
                StoredDocument(
                    rs.getString("file_name"),
                    rs.getString("content_type"),
                    EncryptedDocument(rs.getBytes("ciphertext"), rs.getBytes("iv"), rs.getString("key_version")),
                )
            }.optional()
            .orElse(null)

    private fun profile(rs: ResultSet) =
        StockistRow(
            id = StockistId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            areaId = AreaId(rs.getObject("area_id", UUID::class.java)),
            userId = rs.getObject("user_id", UUID::class.java)?.let(::UserId),
            displayName = rs.getString("display_name"),
            phone = PhoneNumber.parse(rs.getString("phone")),
            address = rs.getString("address"),
            location = GeoPoint(rs.getDouble("lat"), rs.getDouble("lng")),
            storagePoint = rs.getString("storage_point"),
            preferredLanguage = rs.getString("preferred_language"),
            status = StockistStatus.valueOf(rs.getString("status")),
            statusReason = rs.getString("status_reason"),
            appliedAt = rs.getTimestamp("applied_at").toInstant(),
            approvedAt = rs.getTimestamp("approved_at")?.toInstant(),
        )
}
