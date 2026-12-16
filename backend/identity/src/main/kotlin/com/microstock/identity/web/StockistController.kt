// Stockist applications, documents and ops verification.
// Module: identity (module 1). Rules: IDN-02, IDN-03, IDN-04, OPS-01.

package com.microstock.identity.web

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.application.StockistApplication
import com.microstock.identity.application.StockistApplicationService
import com.microstock.identity.application.StockistApplicationView
import com.microstock.identity.application.StockistVerificationService
import com.microstock.identity.application.UploadedFile
import com.microstock.identity.application.VerificationDecision
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import jakarta.validation.Valid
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

/** Body of `POST /stockists/applications` (K7). */
data class StockistApplicationBody(
    @field:NotBlank(message = "Please enter your name.") val displayName: String,
    val cityId: UUID,
    @field:NotBlank(message = "Please enter your address.") val address: String,
    val latitude: Double,
    val longitude: Double,
    val storagePoint: String? = null,
    val preferredLanguage: String = "en",
)

/**
 * Body of `PATCH /stockists/{id}/verification`.
 *
 * @property check the check to decide; leave out to decide the whole application
 * @property decision `APPROVE` or `REJECT` (with or without a check), `SUSPEND` or `REACTIVATE` (without)
 * @property reason why (OPS-01); shown to the stockist on rejections
 */
data class VerificationBody(
    val check: StockistCheck? = null,
    val decision: VerificationDecision,
    @field:NotBlank(message = "Please give a reason for this decision.") val reason: String,
)

/** Stockist endpoints. A stockist sees only their own profile; ops see all (IDN-03). */
@RestController
@RequestMapping("/api/v1/stockists")
class StockistController(
    private val applications: StockistApplicationService,
    private val verification: StockistVerificationService,
) {
    /**
     * Submits an application for the signed-in phone user (role `stockist`). Then upload each document.
     *
     * @throws ValidationException if the address is outside every delivery area
     */
    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('STOCKIST')")
    fun apply(
        @Valid @RequestBody body: StockistApplicationBody,
    ): StockistApplicationView {
        val location =
            runCatching { GeoPoint(body.latitude, body.longitude) }.getOrElse {
                throw ValidationException(
                    it.message ?: "Bad location",
                )
            }
        return applications.apply(
            CurrentUser.require(),
            StockistApplication(body.displayName, CityId(body.cityId), body.address, location, body.storagePoint, body.preferredLanguage),
        )
    }

    /** The approvals queue for ops (O4): applications in the given statuses, oldest first. */
    @GetMapping("/applications")
    @PreAuthorize("hasRole('OPS')")
    fun queue(
        @RequestParam(defaultValue = "APPLIED") status: List<StockistStatus>,
    ): List<StockistApplicationView> = verification.queue(status)

    /** One application with its checks: the stockist's own, or any for ops. */
    @GetMapping("/{id}")
    fun application(
        @PathVariable id: UUID,
    ): StockistApplicationView = applications.application(CurrentUser.require(), StockistId(id))

    /**
     * Uploads the document for one check (photo or PDF). It is encrypted before storage (IDN-04).
     *
     * @throws ValidationException for unsupported types or empty files
     */
    @PutMapping("/{id}/documents/{check}", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        @PathVariable id: UUID,
        @PathVariable check: StockistCheck,
        @RequestPart("file") file: MultipartFile,
    ): StockistApplicationView =
        applications.uploadDocument(
            CurrentUser.require(),
            StockistId(id),
            check,
            UploadedFile(file.originalFilename ?: check.name.lowercase(), file.contentType ?: "", file.bytes),
        )

    /** Streams one document to ops or its owner. IDN-04: every view is audited. */
    @GetMapping("/{id}/documents/{check}")
    fun document(
        @PathVariable id: UUID,
        @PathVariable check: StockistCheck,
    ): ResponseEntity<ByteArray> {
        val content = verification.viewDocument(StockistId(id), check, CurrentUser.require())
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
     * Ops approve or reject one check, or decide the whole application (IDN-02: approval only when
     * all five checks are approved). Every decision needs a reason and is audited (OPS-01).
     *
     * @throws com.microstock.shared.api.errors.DomainException CHECKS_INCOMPLETE (409) or CONFLICT (409)
     */
    @PatchMapping("/{id}/verification")
    @PreAuthorize("hasRole('OPS')")
    fun decide(
        @PathVariable id: UUID,
        @Valid @RequestBody body: VerificationBody,
    ): StockistApplicationView = verification.decide(StockistId(id), body.check, body.decision, body.reason, CurrentUser.require())
}
