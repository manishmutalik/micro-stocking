// Brand sign-up, verification documents, ops decisions and plan changes.
// Module: catalogue (module 2). Rules: CAT-02, CAT-05, IDN-03, OPS-01.

package com.microstock.catalogue.web

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.application.BrandDecision
import com.microstock.catalogue.application.BrandFile
import com.microstock.catalogue.application.BrandService
import com.microstock.catalogue.application.BrandSignUp
import com.microstock.catalogue.application.BrandView
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

/** Body of `POST /brands` (B2). Documents are uploaded next, one per check. */
data class BrandSignUpBody(
    @field:NotBlank(message = "Please enter the registered business name.") val legalName: String,
    @field:NotBlank(message = "Please enter the brand name customers see.") val displayName: String,
    val slug: String? = null,
    val cityId: UUID,
    @field:NotBlank(message = "Please enter your GSTIN.") val gstin: String,
    @field:NotBlank(message = "Please enter your FSSAI licence number.") val fssaiLicence: String,
    @field:NotBlank(message = "Please enter a contact name.") val contactName: String,
    @field:Email(message = "Please enter a valid email address.") val contactEmail: String? = null,
    @field:NotBlank(message = "Please enter the account holder's name.") val bankAccountName: String,
    @field:NotBlank(message = "Please enter the IFSC code.") val bankIfsc: String,
    @field:NotBlank(message = "Please enter the account number.") val bankAccountNumber: String,
    val plan: BrandPlan,
)

/**
 * Body of `PATCH /brands/{id}/verification`.
 *
 * @property check the check to decide; leave out to approve or reject the whole brand
 * @property reason why (OPS-01); shown to the brand on rejections
 */
data class BrandVerificationBody(
    val check: BrandCheck? = null,
    val decision: BrandDecision,
    @field:NotBlank(message = "Please give a reason for this decision.") val reason: String,
)

/** Body of `POST /brands/{id}/plan-change`. */
data class PlanChangeBody(
    val plan: BrandPlan,
)

/** Brand endpoints. Brand users reach only their own brand; ops reach all (IDN-03). */
@RestController
@RequestMapping("/api/v1/brands")
class BrandController(
    private val brands: BrandService,
) {
    /**
     * Creates a brand with its plan choice; the caller (a phone-verified brand user) becomes its admin.
     * Call `POST /auth/refresh` afterwards to get a token scoped to the new brand.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('BRAND_USER')")
    fun signUp(
        @Valid @RequestBody body: BrandSignUpBody,
    ): BrandView =
        brands.signUp(
            CurrentUser.require(),
            BrandSignUp(
                body.legalName,
                body.displayName,
                body.slug,
                CityId(body.cityId),
                body.gstin,
                body.fssaiLicence,
                body.contactName,
                body.contactEmail,
                body.bankAccountName,
                body.bankIfsc,
                body.bankAccountNumber,
                body.plan,
            ),
        )

    /** The ops approvals queue (O4 Brands tab). */
    @GetMapping
    @PreAuthorize("hasRole('OPS')")
    fun queue(
        @RequestParam(defaultValue = "PENDING") status: List<BrandStatus>,
    ): List<BrandView> = brands.queue(status)

    /** One brand with its verification state. */
    @GetMapping("/{id}")
    fun brand(
        @PathVariable id: UUID,
    ): BrandView = brands.brand(CurrentUser.require(), BrandId(id))

    /** Uploads the document for one check (PDF or photo), stored encrypted. */
    @PutMapping("/{id}/documents/{check}", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        @PathVariable id: UUID,
        @PathVariable check: BrandCheck,
        @RequestPart("file") file: MultipartFile,
    ): BrandView =
        brands.uploadDocument(
            CurrentUser.require(),
            BrandId(id),
            check,
            BrandFile(file.originalFilename ?: check.name.lowercase(), file.contentType ?: "", file.bytes),
        )

    /** Streams one document to ops or the brand's own users; every view is audited. */
    @GetMapping("/{id}/documents/{check}")
    fun document(
        @PathVariable id: UUID,
        @PathVariable check: BrandCheck,
    ): ResponseEntity<ByteArray> {
        val content = brands.viewDocument(CurrentUser.require(), BrandId(id), check)
        return ResponseEntity
            .ok()
            .contentType(MediaType.parseMediaType(content.contentType))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition
                    .inline()
                    .filename(content.fileName)
                    .build()
                    .toString(),
            ).header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(content.bytes)
    }

    /**
     * Ops approve or reject one check, or the whole brand (CAT-02: approval needs all three checks).
     *
     * @throws com.microstock.shared.api.errors.DomainException CHECKS_INCOMPLETE (409) or CONFLICT (409)
     */
    @PatchMapping("/{id}/verification")
    @PreAuthorize("hasRole('OPS')")
    fun decide(
        @PathVariable id: UUID,
        @Valid @RequestBody body: BrandVerificationBody,
    ): BrandView = brands.decide(CurrentUser.require(), BrandId(id), body.check, body.decision, body.reason)

    /** CAT-05: request a plan change; for a verified brand it starts next billing month. */
    @PostMapping("/{id}/plan-change")
    @PreAuthorize("hasRole('BRAND_USER')")
    fun changePlan(
        @PathVariable id: UUID,
        @RequestBody body: PlanChangeBody,
    ): BrandView = brands.requestPlanChange(CurrentUser.require(), BrandId(id), body.plan)
}
