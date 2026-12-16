// Database access for brands and their verification documents.
// Module: catalogue (module 2). Rules: CAT-02, CAT-05, IDN-03 (callers pass the brand they may see).

package com.microstock.catalogue.infrastructure

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.domain.CheckStatus
import com.microstock.shared.api.crypto.EncryptedDocument
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Date
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** A brand row (bank account number excluded: it stays encrypted in the table). */
data class BrandRow(
    val id: BrandId,
    val cityId: CityId,
    val legalName: String,
    val displayName: String,
    val slug: String,
    val gstin: String?,
    val fssaiLicence: String?,
    val contactName: String?,
    val contactEmail: String?,
    val bankAccountName: String?,
    val bankIfsc: String?,
    val bankAccountLast4: String?,
    val plan: BrandPlan,
    val status: BrandStatus,
    val statusReason: String?,
    val submittedAt: Instant,
    val verifiedAt: Instant?,
    val pendingPlan: BrandPlan?,
    val pendingPlanFrom: LocalDate?,
)

/** Metadata of one brand document (never the content). */
data class BrandDocumentRow(
    val check: BrandCheck,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Int,
    val status: CheckStatus,
    val reviewNote: String?,
    val reviewedAt: Instant?,
    val uploadedAt: Instant,
)

/** A brand document's encrypted content. */
data class StoredBrandDocument(
    val fileName: String,
    val contentType: String,
    val encrypted: EncryptedDocument,
)

/** Brands and brand documents. */
@Repository
class JdbcBrands(
    private val jdbc: JdbcClient,
) {
    /** One brand, or null. */
    fun find(id: BrandId): BrandRow? = one("SELECT * FROM brands WHERE id = :id", "id" to id.value)

    /** One brand, locked for a status or plan change. */
    fun findForUpdate(id: BrandId): BrandRow? = one("SELECT * FROM brands WHERE id = :id FOR UPDATE", "id" to id.value)

    /** The brand with store address [slug], or null. */
    fun findBySlug(slug: String): BrandRow? = one("SELECT * FROM brands WHERE slug = :slug", "slug" to slug)

    /** Whether [slug] is taken. */
    fun slugTaken(slug: String): Boolean =
        jdbc
            .sql("SELECT count(*) FROM brands WHERE slug = :slug")
            .param("slug", slug)
            .query(Long::class.java)
            .single() > 0

    /** Brands in [statuses], oldest sign-up first (the ops approvals queue). */
    fun listByStatus(statuses: Collection<BrandStatus>): List<BrandRow> =
        jdbc
            .sql("SELECT * FROM brands WHERE status IN (:statuses) ORDER BY submitted_at, id")
            .param("statuses", statuses.map { it.name })
            .query { rs, _ -> row(rs) }
            .list()

    /** Stores a new brand sign-up with its encrypted bank account number. */
    fun insert(
        row: BrandRow,
        bankAccount: EncryptedDocument,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO brands (id, city_id, legal_name, display_name, slug, gstin, fssai_licence, contact_name, contact_email,
                                    bank_account_name, bank_ifsc, bank_account_last4, bank_account_ciphertext, bank_account_iv,
                                    bank_account_key_version, plan, status, submitted_at)
                VALUES (:id, :cityId, :legalName, :displayName, :slug, :gstin, :fssai, :contactName, :contactEmail,
                        :bankName, :ifsc, :last4, :ciphertext, :iv, :keyVersion, :plan, :status, :submittedAt)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("legalName", row.legalName)
            .param("displayName", row.displayName)
            .param("slug", row.slug)
            .param("gstin", row.gstin)
            .param("fssai", row.fssaiLicence)
            .param("contactName", row.contactName)
            .param("contactEmail", row.contactEmail)
            .param("bankName", row.bankAccountName)
            .param("ifsc", row.bankIfsc)
            .param("last4", row.bankAccountLast4)
            .param("ciphertext", bankAccount.ciphertext)
            .param("iv", bankAccount.iv)
            .param("keyVersion", bankAccount.keyVersion)
            .param("plan", row.plan.name)
            .param("status", row.status.name)
            .param("submittedAt", Timestamp.from(row.submittedAt))
            .update()
    }

    /** Changes the status, with the reason shown to the brand. */
    fun updateStatus(
        id: BrandId,
        status: BrandStatus,
        reason: String?,
        verifiedAt: Instant?,
    ) {
        jdbc
            .sql("UPDATE brands SET status = :status, status_reason = :reason, verified_at = COALESCE(:at, verified_at) WHERE id = :id")
            .param("id", id.value)
            .param("status", status.name)
            .param("reason", reason)
            .param("at", verifiedAt?.let(Timestamp::from))
            .update()
    }

    /** Sets the plan now (sign-up, or a due pending change) and clears any pending change. */
    fun setPlan(
        id: BrandId,
        plan: BrandPlan,
    ) {
        jdbc
            .sql("UPDATE brands SET plan = :plan, pending_plan = NULL, pending_plan_from = NULL WHERE id = :id")
            .param("id", id.value)
            .param("plan", plan.name)
            .update()
    }

    /** CAT-05: schedules a plan change for [from]. */
    fun schedulePlan(
        id: BrandId,
        plan: BrandPlan,
        from: LocalDate,
    ) {
        jdbc
            .sql("UPDATE brands SET pending_plan = :plan, pending_plan_from = :from WHERE id = :id")
            .param("id", id.value)
            .param("plan", plan.name)
            .param("from", Date.valueOf(from))
            .update()
    }

    /** Brands with a pending plan change due on or before [today] (any city; the caller checks each city's date). */
    fun withPendingPlanDue(today: LocalDate): List<BrandRow> =
        jdbc
            .sql("SELECT * FROM brands WHERE pending_plan IS NOT NULL AND pending_plan_from <= :today")
            .param("today", Date.valueOf(today))
            .query { rs, _ -> row(rs) }
            .list()

    /** Changes the store address. */
    fun updateSlug(
        id: BrandId,
        slug: String,
    ) {
        jdbc
            .sql("UPDATE brands SET slug = :slug WHERE id = :id")
            .param("id", id.value)
            .param("slug", slug)
            .update()
    }

    /** Document metadata of one brand. */
    fun documents(id: BrandId): List<BrandDocumentRow> =
        jdbc
            .sql(
                """
                SELECT check_type, file_name, content_type, size_bytes, status, review_note, reviewed_at, uploaded_at
                FROM brand_documents WHERE brand_id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .query { rs, _ ->
                BrandDocumentRow(
                    check = BrandCheck.valueOf(rs.getString("check_type")),
                    fileName = rs.getString("file_name"),
                    contentType = rs.getString("content_type"),
                    sizeBytes = rs.getInt("size_bytes"),
                    status = CheckStatus.valueOf(rs.getString("status")),
                    reviewNote = rs.getString("review_note"),
                    reviewedAt = rs.getTimestamp("reviewed_at")?.toInstant(),
                    uploadedAt = rs.getTimestamp("uploaded_at").toInstant(),
                )
            }.list()

    /** Stores or replaces one document; a new upload always goes back to review. */
    fun upsertDocument(
        brand: BrandRow,
        check: BrandCheck,
        fileName: String,
        contentType: String,
        sizeBytes: Int,
        encrypted: EncryptedDocument,
        status: CheckStatus = CheckStatus.PENDING,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO brand_documents (id, city_id, brand_id, check_type, file_name, content_type, size_bytes,
                                             ciphertext, iv, key_version, status)
                VALUES (:id, :cityId, :brandId, :check, :fileName, :contentType, :size, :ciphertext, :iv, :keyVersion, :status)
                ON CONFLICT (brand_id, check_type) DO UPDATE SET
                    file_name = excluded.file_name, content_type = excluded.content_type, size_bytes = excluded.size_bytes,
                    ciphertext = excluded.ciphertext, iv = excluded.iv, key_version = excluded.key_version,
                    status = excluded.status, review_note = NULL, reviewed_by = NULL, reviewed_at = NULL, uploaded_at = now()
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", brand.cityId.value)
            .param("brandId", brand.id.value)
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

    /** Records ops' decision on one check. @return false if nothing was uploaded for it */
    fun reviewDocument(
        id: BrandId,
        check: BrandCheck,
        status: CheckStatus,
        note: String,
        reviewer: String,
        at: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                UPDATE brand_documents SET status = :status, review_note = :note, reviewed_by = :reviewer, reviewed_at = :at
                WHERE brand_id = :id AND check_type = :check
                """.trimIndent(),
            ).param("id", id.value)
            .param("check", check.name)
            .param("status", status.name)
            .param("note", note)
            .param("reviewer", reviewer)
            .param("at", Timestamp.from(at))
            .update() == 1

    /** One document's encrypted content, or null. */
    fun documentContent(
        id: BrandId,
        check: BrandCheck,
    ): StoredBrandDocument? =
        jdbc
            .sql(
                """
                SELECT file_name, content_type, ciphertext, iv, key_version
                FROM brand_documents WHERE brand_id = :id AND check_type = :check
                """.trimIndent(),
            ).param("id", id.value)
            .param("check", check.name)
            .query { rs, _ ->
                StoredBrandDocument(
                    rs.getString("file_name"),
                    rs.getString("content_type"),
                    EncryptedDocument(rs.getBytes("ciphertext"), rs.getBytes("iv"), rs.getString("key_version")),
                )
            }.optional()
            .orElse(null)

    private fun one(
        sql: String,
        param: Pair<String, Any>,
    ): BrandRow? =
        jdbc
            .sql(sql)
            .param(param.first, param.second)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    private fun row(rs: ResultSet) =
        BrandRow(
            id = BrandId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            legalName = rs.getString("legal_name"),
            displayName = rs.getString("display_name"),
            slug = rs.getString("slug"),
            gstin = rs.getString("gstin"),
            fssaiLicence = rs.getString("fssai_licence"),
            contactName = rs.getString("contact_name"),
            contactEmail = rs.getString("contact_email"),
            bankAccountName = rs.getString("bank_account_name"),
            bankIfsc = rs.getString("bank_ifsc"),
            bankAccountLast4 = rs.getString("bank_account_last4"),
            plan = BrandPlan.valueOf(rs.getString("plan")),
            status = BrandStatus.valueOf(rs.getString("status")),
            statusReason = rs.getString("status_reason"),
            submittedAt = rs.getTimestamp("submitted_at").toInstant(),
            verifiedAt = rs.getTimestamp("verified_at")?.toInstant(),
            pendingPlan = rs.getString("pending_plan")?.let(BrandPlan::valueOf),
            pendingPlanFrom = rs.getDate("pending_plan_from")?.toLocalDate(),
        )
}
