// What the stockist application and approval endpoints return. Module: identity (module 1).

package com.microstock.identity.application

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.domain.CheckStatus
import com.microstock.identity.domain.StockistVerification
import com.microstock.identity.infrastructure.DocumentRow
import com.microstock.identity.infrastructure.StockistRow
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import java.time.Instant

/**
 * One verification check as shown in the stockist app (K7) and the ops approvals screen (O4).
 *
 * @property document file name and type of the uploaded document, null if nothing is uploaded yet
 * @property reviewNote why ops rejected it, in plain words, so the stockist knows what to fix
 */
data class CheckView(
    val check: StockistCheck,
    val label: String,
    val status: CheckStatus,
    val document: DocumentInfo?,
    val reviewNote: String?,
    val reviewedAt: Instant?,
)

/** Metadata of an uploaded document; the content is fetched separately (and that view is audited, IDN-04). */
data class DocumentInfo(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Int,
    val uploadedAt: Instant,
)

/**
 * A stockist application with its five checks.
 *
 * @property approvedChecks e.g. 4 for "4 of 5 checks"
 * @property canApprove true when all five checks are approved (IDN-02)
 */
data class StockistApplicationView(
    val id: StockistId,
    val cityId: CityId,
    val areaId: AreaId,
    val areaName: String?,
    val displayName: String,
    val phone: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val storagePoint: String?,
    val preferredLanguage: String,
    val status: StockistStatus,
    val statusReason: String?,
    val appliedAt: Instant,
    val approvedAt: Instant?,
    val approvedChecks: Int,
    val totalChecks: Int,
    val canApprove: Boolean,
    val checks: List<CheckView>,
)

/** Builds [StockistApplicationView] from rows. */
internal fun applicationView(
    row: StockistRow,
    documents: List<DocumentRow>,
    areaName: String?,
): StockistApplicationView {
    val byCheck = documents.associateBy { it.check }
    val verification = StockistVerification(byCheck.mapValues { it.value.status })
    return StockistApplicationView(
        id = row.id,
        cityId = row.cityId,
        areaId = row.areaId,
        areaName = areaName,
        displayName = row.displayName,
        phone = row.phone.value,
        address = row.address,
        latitude = row.location.latitude,
        longitude = row.location.longitude,
        storagePoint = row.storagePoint,
        preferredLanguage = row.preferredLanguage,
        status = row.status,
        statusReason = row.statusReason,
        appliedAt = row.appliedAt,
        approvedAt = row.approvedAt,
        approvedChecks = verification.approvedCount,
        totalChecks = StockistCheck.entries.size,
        canApprove = verification.canApprove,
        checks =
            verification.checks.map { (check, status) ->
                val doc = byCheck[check]
                CheckView(
                    check = check,
                    label = check.label,
                    status = status,
                    document = doc?.let { DocumentInfo(it.fileName, it.contentType, it.sizeBytes, it.uploadedAt) },
                    reviewNote = doc?.reviewNote,
                    reviewedAt = doc?.reviewedAt,
                )
            },
    )
}
