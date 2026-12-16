// What the brand endpoints return. Module: catalogue (module 2).

package com.microstock.catalogue.application

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.domain.BrandVerification
import com.microstock.catalogue.domain.CheckStatus
import com.microstock.catalogue.infrastructure.BrandDocumentRow
import com.microstock.catalogue.infrastructure.BrandRow
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import java.time.Instant
import java.time.LocalDate

/** One brand verification check (O4 Brands tab, B2 verification tracking). */
data class BrandCheckView(
    val check: BrandCheck,
    val label: String,
    val status: CheckStatus,
    val document: BrandDocumentInfo?,
    val reviewNote: String?,
    val reviewedAt: Instant?,
)

/** Metadata of an uploaded brand document. The content is fetched separately and that view is audited. */
data class BrandDocumentInfo(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Int,
    val uploadedAt: Instant,
)

/**
 * A brand with its verification state. The bank account number is never returned, only its last 4 digits.
 *
 * @property canApprove true when all three checks are approved (CAT-02)
 * @property pendingPlan CAT-05: the plan that starts on [pendingPlanFrom]
 */
data class BrandView(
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
    val pendingPlan: BrandPlan?,
    val pendingPlanFrom: LocalDate?,
    val status: BrandStatus,
    val statusReason: String?,
    val submittedAt: Instant,
    val verifiedAt: Instant?,
    val approvedChecks: Int,
    val totalChecks: Int,
    val canApprove: Boolean,
    val checks: List<BrandCheckView>,
)

/** Builds a [BrandView]. */
internal fun brandView(
    row: BrandRow,
    documents: List<BrandDocumentRow>,
): BrandView {
    val byCheck = documents.associateBy { it.check }
    val verification = BrandVerification(byCheck.mapValues { it.value.status })
    return BrandView(
        id = row.id,
        cityId = row.cityId,
        legalName = row.legalName,
        displayName = row.displayName,
        slug = row.slug,
        gstin = row.gstin,
        fssaiLicence = row.fssaiLicence,
        contactName = row.contactName,
        contactEmail = row.contactEmail,
        bankAccountName = row.bankAccountName,
        bankIfsc = row.bankIfsc,
        bankAccountLast4 = row.bankAccountLast4,
        plan = row.plan,
        pendingPlan = row.pendingPlan,
        pendingPlanFrom = row.pendingPlanFrom,
        status = row.status,
        statusReason = row.statusReason,
        submittedAt = row.submittedAt,
        verifiedAt = row.verifiedAt,
        approvedChecks = verification.approvedCount,
        totalChecks = BrandCheck.entries.size,
        canApprove = verification.canApprove,
        checks =
            verification.checks.map { (check, status) ->
                val doc = byCheck[check]
                BrandCheckView(
                    check,
                    check.label,
                    status,
                    doc?.let { BrandDocumentInfo(it.fileName, it.contentType, it.sizeBytes, it.uploadedAt) },
                    doc?.reviewNote,
                    doc?.reviewedAt,
                )
            },
    )
}
