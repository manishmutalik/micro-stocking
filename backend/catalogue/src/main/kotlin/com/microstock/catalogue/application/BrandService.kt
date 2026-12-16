// Brand sign-up, documents, verification by ops, and plan changes.
// Module: catalogue (module 2). Rules: CAT-02, CAT-05, IDN-03, OPS-01.

package com.microstock.catalogue.application

import com.microstock.catalogue.api.BrandApproved
import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandPlanChanged
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.CATALOGUE_MODULE
import com.microstock.catalogue.domain.BrandFormats
import com.microstock.catalogue.domain.BrandVerification
import com.microstock.catalogue.domain.CheckStatus
import com.microstock.catalogue.domain.PlanChanges
import com.microstock.catalogue.infrastructure.BrandRow
import com.microstock.catalogue.infrastructure.JdbcBrands
import com.microstock.identity.api.IdentityApi
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** Everything a brand enters at sign-up (B2: business details, documents, plan). */
data class BrandSignUp(
    val legalName: String,
    val displayName: String,
    val slug: String?,
    val cityId: CityId,
    val gstin: String,
    val fssaiLicence: String,
    val contactName: String,
    val contactEmail: String?,
    val bankAccountName: String,
    val bankIfsc: String,
    val bankAccountNumber: String,
    val plan: BrandPlan,
)

/** A file received from the brand portal. */
class BrandFile(
    val fileName: String,
    val contentType: String,
    val bytes: ByteArray,
)

/** A decrypted brand document for an authorised viewer. */
class BrandDocumentContent(
    val fileName: String,
    val contentType: String,
    val bytes: ByteArray,
)

/** What ops decide in `PATCH /brands/{id}/verification`. */
enum class BrandDecision { APPROVE, REJECT }

/** Brand use cases. */
@Service
class BrandService(
    private val brands: JdbcBrands,
    private val identity: IdentityApi,
    private val cities: CityDirectory,
    private val cipher: DocumentCipher,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
    private val clock: Clock,
) {
    /**
     * Creates a brand from a sign-up and makes the caller its first admin. The brand starts `PENDING`;
     * its products stay off the Storefront until ops approve its three checks (CAT-02).
     *
     * @throws ValidationException for malformed GSTIN, FSSAI, IFSC or account numbers, or a taken store address
     * @throws DomainException with FORBIDDEN if the caller is not a brand user, CONFLICT if they already have a brand
     */
    @Transactional
    fun signUp(
        caller: AuthenticatedUser,
        request: BrandSignUp,
    ): BrandView {
        checkCanSignUp(caller, request)
        val slug = freeSlug(request)
        val account = BrandFormats.accountNumber(request.bankAccountNumber)
        val row =
            BrandRow(
                id = BrandId.new(),
                cityId = request.cityId,
                legalName = request.legalName.trim(),
                displayName = request.displayName.trim(),
                slug = slug,
                gstin = BrandFormats.gstin(request.gstin),
                fssaiLicence = BrandFormats.fssai(request.fssaiLicence),
                contactName = request.contactName.trim(),
                contactEmail = request.contactEmail?.trim()?.ifBlank { null },
                bankAccountName = request.bankAccountName.trim(),
                bankIfsc = BrandFormats.ifsc(request.bankIfsc),
                bankAccountLast4 = account.takeLast(LAST_DIGITS),
                plan = request.plan,
                status = BrandStatus.PENDING,
                statusReason = null,
                submittedAt = Instant.now(clock),
                verifiedAt = null,
                pendingPlan = null,
                pendingPlanFrom = null,
            )
        brands.insert(row, cipher.encrypt(account.toByteArray()))
        identity.addBrandAdmin(row.id, row.cityId, caller.userId, row.contactName ?: row.displayName, row.contactEmail)
        return brandView(row, emptyList())
    }

    private fun checkCanSignUp(
        caller: AuthenticatedUser,
        request: BrandSignUp,
    ) {
        if (Role.BRAND_USER !in caller.roles) {
            throw DomainException(ErrorCode.FORBIDDEN, "Sign in with your phone number to sign up a brand.")
        }
        if (caller.brandId != null) throw DomainException(ErrorCode.CONFLICT, "You already belong to a brand.")
        cities.city(request.cityId) ?: throw ValidationException("Please choose a city we serve.", mapOf("field" to "cityId"))
    }

    private fun freeSlug(request: BrandSignUp): String {
        val slug = BrandFormats.slug(request.slug?.takeIf { it.isNotBlank() } ?: BrandFormats.slugFrom(request.displayName))
        if (brands.slugTaken(slug)) {
            throw ValidationException("The store address '$slug' is taken. Please choose another.", mapOf("field" to "slug"))
        }
        return slug
    }

    /** One brand (IDN-03: the caller's own brand, or any for ops). @throws NotFoundException otherwise */
    @Transactional(readOnly = true)
    fun brand(
        caller: AuthenticatedUser,
        id: BrandId,
    ): BrandView = view(accessible(caller, id))

    /** The ops approvals queue: brands in [statuses], oldest first. */
    @Transactional(readOnly = true)
    fun queue(statuses: Collection<BrandStatus>): List<BrandView> = brands.listByStatus(statuses).map(::view)

    /**
     * Uploads (or replaces) the document for one check. Stored encrypted; goes back to review.
     *
     * @throws ValidationException for unsupported or empty files
     * @throws DomainException with CONFLICT once the brand is no longer pending
     */
    @Transactional
    fun uploadDocument(
        caller: AuthenticatedUser,
        id: BrandId,
        check: BrandCheck,
        file: BrandFile,
    ): BrandView {
        val row = accessible(caller, id)
        if (row.status !=
            BrandStatus.PENDING
        ) {
            throw DomainException(ErrorCode.CONFLICT, "Documents can only be changed while verification is pending.")
        }
        if (file.contentType !in ALLOWED_TYPES) throw ValidationException("Please upload a PDF or a photo (JPEG or PNG).")
        if (file.bytes.isEmpty()) throw ValidationException("The file is empty. Please choose the document again.")
        brands.upsertDocument(row, check, file.fileName.take(MAX_FILE_NAME), file.contentType, file.bytes.size, cipher.encrypt(file.bytes))
        return view(row)
    }

    /** Decrypts one document for ops or the brand's own users; every view is audited. @throws NotFoundException */
    @Transactional
    fun viewDocument(
        caller: AuthenticatedUser,
        id: BrandId,
        check: BrandCheck,
    ): BrandDocumentContent {
        val row = accessible(caller, id)
        val stored = brands.documentContent(id, check) ?: throw NotFoundException("Document", "$id/$check")
        audit.record(
            AuditEntry(AuditCategory.ACCESS, "brand.document.viewed", "BrandDocument", "$id/$check", caller.auditLabel(), row.cityId),
        )
        return BrandDocumentContent(stored.fileName, stored.contentType, cipher.decrypt(stored.encrypted))
    }

    /**
     * Ops decide one check, or the whole brand. Approving the brand needs all three checks approved
     * (CAT-02) and publishes `BrandApproved`. Every decision needs a reason and is audited (OPS-01).
     *
     * @throws DomainException with CHECKS_INCOMPLETE if approval comes before every check passed,
     *   CONFLICT if the brand is not pending or the document is missing
     */
    @Transactional
    fun decide(
        caller: AuthenticatedUser,
        id: BrandId,
        check: BrandCheck?,
        decision: BrandDecision,
        reason: String,
    ): BrandView {
        if (reason.isBlank()) throw ValidationException("Please give a reason for this decision.", mapOf("field" to "reason"))
        val row = brands.findForUpdate(id) ?: throw NotFoundException("Brand", id)
        if (row.status != BrandStatus.PENDING) {
            throw DomainException(ErrorCode.CONFLICT, "This brand is ${row.status.name.lowercase()}, so this decision isn't possible.")
        }
        val now = Instant.now(clock)
        if (check != null) {
            val status = if (decision == BrandDecision.APPROVE) CheckStatus.APPROVED else CheckStatus.REJECTED
            if (!brands.reviewDocument(id, check, status, reason.trim(), caller.auditLabel(), now)) {
                throw DomainException(ErrorCode.CONFLICT, "No ${check.label} document has been uploaded yet.")
            }
            record(row, "brand.check.${status.name.lowercase()}", caller, reason, mapOf("check" to check, "status" to status))
        } else if (decision == BrandDecision.APPROVE) {
            approve(row, now)
            record(row, "brand.approve", caller, reason, mapOf("status" to BrandStatus.VERIFIED))
        } else {
            brands.updateStatus(id, BrandStatus.REJECTED, reason.trim(), null)
            record(row, "brand.reject", caller, reason, mapOf("status" to BrandStatus.REJECTED))
        }
        return view(requireNotNull(brands.find(id)))
    }

    /**
     * A brand asks to change plan (BRP-02, from billing).
     *
     * CAT-05: Storefront → Fulfil keeps every SKU, stock and stockist; for a verified brand it takes effect
     * on the first day of the next billing month (in the brand's city time zone) and publishes
     * `BrandPlanChanged`. A brand still pending verification hasn't been billed yet, so its choice changes now.
     *
     * @throws DomainException with FORBIDDEN for non-members, CONFLICT for a change CAT-05 doesn't cover
     */
    @Transactional
    fun requestPlanChange(
        caller: AuthenticatedUser,
        id: BrandId,
        plan: BrandPlan,
    ): BrandView {
        val row = accessible(caller, id)
        if (Role.BRAND_USER !in caller.roles) throw DomainException(ErrorCode.FORBIDDEN, "Only the brand's team can change its plan.")
        if (!PlanChanges.isAllowed(row.plan, plan)) {
            throw DomainException(
                ErrorCode.CONFLICT,
                "Plan changes from ${row.plan.label()} to ${plan.label()} aren't available yet. Please contact us.",
            )
        }
        brands.findForUpdate(id) // lock the row so two plan requests can't race
        if (row.status == BrandStatus.PENDING) {
            brands.setPlan(id, plan)
        } else {
            val effectiveFrom = PlanChanges.effectiveFrom(today(row.cityId))
            brands.schedulePlan(id, plan, effectiveFrom)
            outbox.append(CATALOGUE_MODULE, BrandPlanChanged(id, row.plan, plan, effectiveFrom, row.cityId))
        }
        return view(requireNotNull(brands.find(id)))
    }

    /**
     * CAT-05: switches brands whose pending plan change is due (first day of the new billing month).
     * Runs daily from [PlanChangeJob]; safe to run more than once.
     *
     * @return how many brands changed plan
     */
    @Transactional
    fun applyDuePlanChanges(): Int =
        brands.withPendingPlanDue(LocalDate.now(clock).plusDays(1)).count { row ->
            val due = row.pendingPlanFrom?.let { !it.isAfter(today(row.cityId)) } ?: false
            if (due) brands.setPlan(row.id, requireNotNull(row.pendingPlan))
            due
        }

    // CAT-02: approval needs GST registration, FSSAI licence and bank account all approved.
    private fun approve(
        row: BrandRow,
        now: Instant,
    ) {
        val verification = BrandVerification(brands.documents(row.id).associate { it.check to it.status })
        if (!verification.canApprove) {
            throw DomainException(
                CatalogueErrors.CHECKS_INCOMPLETE,
                "All three checks must be approved first. Still open: ${verification.outstanding.joinToString { it.label }}.",
                mapOf("outstanding" to verification.outstanding),
            )
        }
        brands.updateStatus(row.id, BrandStatus.VERIFIED, null, now)
        outbox.append(CATALOGUE_MODULE, BrandApproved(row.id, row.plan, row.cityId))
    }

    // IDN-03: brand users reach only their own brand; ops reach every brand. Others get "not found".
    internal fun accessible(
        caller: AuthenticatedUser,
        id: BrandId,
    ): BrandRow {
        val row = brands.find(id)
        if (row == null || !caller.canAccessBrand(id)) throw NotFoundException("Brand", id)
        return row
    }

    private fun view(row: BrandRow) = brandView(row, brands.documents(row.id))

    private fun today(cityId: CityId): LocalDate = LocalDate.now(clock.withZone(cities.city(cityId)?.timezone ?: clock.zone))

    // OPS-01: approval decisions carry a reason and go to the audit log.
    private fun record(
        row: BrandRow,
        action: String,
        caller: AuthenticatedUser,
        reason: String,
        after: Any,
    ) {
        audit.record(
            AuditEntry(
                AuditCategory.APPROVALS,
                action,
                "Brand",
                row.id.toString(),
                caller.auditLabel(),
                row.cityId,
                reason.trim(),
                mapOf(
                    "status" to row.status,
                ),
                after,
            ),
        )
    }

    private fun BrandPlan.label() = name.lowercase().replaceFirstChar { it.uppercase() }

    private companion object {
        val ALLOWED_TYPES = setOf("image/jpeg", "image/png", "application/pdf")
        const val MAX_FILE_NAME = 200
        const val LAST_DIGITS = 4
    }
}
