// Stockist applications: apply, upload the five documents, see the application.
// Module: identity (module 1). Rules: IDN-02 (five checks), IDN-03 (own profile only), IDN-04 (encrypted).

package com.microstock.identity.application

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.infrastructure.JdbcStockists
import com.microstock.identity.infrastructure.JdbcUsers
import com.microstock.identity.infrastructure.StockistRow
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.AreaSummary
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/**
 * What an applicant fills in (K7 "Become a stockist").
 *
 * @property storagePoint where the stock will be kept at home, e.g. "Spare room cupboard"; the FSSAI
 *   registration check is for this storage point (IDN-02)
 * @property preferredLanguage `en`, `hi` or `mr` (NTF-03, STK-02)
 */
data class StockistApplication(
    val displayName: String,
    val cityId: CityId,
    val address: String,
    val location: GeoPoint,
    val storagePoint: String?,
    val preferredLanguage: String,
)

/** An uploaded file, as received from the app. */
class UploadedFile(
    val fileName: String,
    val contentType: String,
    val bytes: ByteArray,
)

/** Applicant-side use cases. */
@Service
class StockistApplicationService(
    private val stockists: JdbcStockists,
    private val users: JdbcUsers,
    private val areas: AreaLocator,
    private val cities: CityDirectory,
    private val cipher: DocumentCipher,
    private val clock: Clock,
) {
    /**
     * Submits an application for the signed-in phone user. The applicant then uploads the five
     * documents; the application stays `APPLIED` until ops approve every check (IDN-02).
     *
     * @throws ValidationException if the address is outside every delivery area, or a field is invalid
     * @throws DomainException with CONFLICT if this phone already has an application or profile
     */
    @Transactional
    fun apply(
        applicant: AuthenticatedUser,
        application: StockistApplication,
    ): StockistApplicationView {
        requireApplicant(applicant)
        val user = users.find(applicant.userId) ?: throw NotFoundException("User", applicant.userId)
        if (stockists.findByPhone(user.phone) != null) {
            throw DomainException(ErrorCode.CONFLICT, "You have already applied with this phone number.")
        }
        val area = servedArea(application)
        val row =
            StockistRow(
                id = StockistId.new(),
                cityId = application.cityId,
                areaId = area.id,
                userId = user.id,
                displayName = application.displayName.trim(),
                phone = user.phone,
                address = application.address.trim(),
                location = application.location,
                storagePoint = application.storagePoint?.trim()?.ifBlank { null },
                preferredLanguage = application.preferredLanguage,
                status = StockistStatus.APPLIED,
                statusReason = null,
                appliedAt = Instant.now(clock),
                approvedAt = null,
            )
        stockists.insert(row)
        users.nameIfMissing(user.id, row.displayName)
        return applicationView(row, emptyList(), area.name)
    }

    private fun servedArea(application: StockistApplication): AreaSummary {
        if (application.preferredLanguage !in LANGUAGES) throw ValidationException("Please choose English, Hindi or Marathi.")
        cities.city(application.cityId) ?: throw ValidationException("Please choose a city we serve.")
        return areas.areaContaining(application.cityId, application.location)
            ?: throw ValidationException(
                "We don't serve this address yet. We'll be in touch when we open in your area.",
                mapOf("field" to "location"),
            )
    }

    /**
     * Uploads (or replaces) the document for one check. The document is encrypted before it is
     * stored (IDN-04) and goes to ops for review. Ops may also upload on an applicant's behalf
     * (the "We'll help" FSSAI registration in K7).
     *
     * @throws NotFoundException if the stockist doesn't exist or isn't the caller's (IDN-03)
     * @throws ValidationException for an unsupported file type or an empty file
     * @throws DomainException with CONFLICT once the application is no longer under review
     */
    @Transactional
    fun uploadDocument(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        check: StockistCheck,
        file: UploadedFile,
    ): StockistApplicationView {
        val row = ownedProfile(caller, stockistId)
        if (row.status != StockistStatus.APPLIED) {
            throw DomainException(ErrorCode.CONFLICT, "This application is ${row.status.name.lowercase()}; documents can't be changed.")
        }
        if (file.contentType !in ALLOWED_TYPES) throw ValidationException("Please upload a photo (JPEG or PNG) or a PDF.")
        if (file.bytes.isEmpty()) throw ValidationException("The file is empty. Please choose the document again.")
        stockists.upsertDocument(
            row,
            check,
            file.fileName.take(MAX_FILE_NAME),
            file.contentType,
            file.bytes.size,
            cipher.encrypt(file.bytes),
        )
        return view(row)
    }

    /**
     * The caller's own application (or any application, for ops).
     *
     * @throws NotFoundException if it doesn't exist or isn't the caller's (IDN-03)
     */
    @Transactional(readOnly = true)
    fun application(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): StockistApplicationView = view(ownedProfile(caller, stockistId))

    private fun view(row: StockistRow) = applicationView(row, stockists.documents(row.id), areas.area(row.areaId)?.name)

    // IDN-03: a stockist sees only their own profile; ops see all. Others get "not found".
    private fun ownedProfile(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): StockistRow {
        val row = stockists.find(stockistId)
        if (row == null || !caller.canAccessStockist(stockistId)) throw NotFoundException("Stockist", stockistId)
        return row
    }

    private fun requireApplicant(caller: AuthenticatedUser) {
        if (Role.STOCKIST !in caller.roles) {
            throw DomainException(ErrorCode.FORBIDDEN, "Please sign in with your phone number to apply.")
        }
    }

    internal companion object {
        val LANGUAGES = setOf("en", "hi", "mr")
        val ALLOWED_TYPES = setOf("image/jpeg", "image/png", "application/pdf")
        const val MAX_FILE_NAME = 200
    }
}
