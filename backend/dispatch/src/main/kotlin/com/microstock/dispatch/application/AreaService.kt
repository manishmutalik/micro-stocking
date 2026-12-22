// Delivery areas: create, open or pause them, and record brand commitments (ops console `areas`).
// Module: dispatch (module 5). Rules: DSP-07 (an area opens only with enough committed brands and an
// approved stockist), OPS-01 (changes audited with a reason).

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.domain.AreaOpening
import com.microstock.dispatch.domain.AreaOpeningCheck
import com.microstock.dispatch.infrastructure.AreaRow
import com.microstock.dispatch.infrastructure.CommitmentRow
import com.microstock.dispatch.infrastructure.JdbcAvailability
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** An area with its commitments and the DSP-07 check. */
data class AreaDetailView(
    val id: AreaId,
    val cityId: CityId,
    val name: String,
    val status: String,
    val boundary: List<GeoPoint>,
    val commitments: List<CommitmentView>,
    val opening: AreaOpeningCheck,
    val postcodes: List<String> = emptyList(),
)

/** A brand's commitment. */
data class CommitmentView(
    val brandId: BrandId,
    val ordersPerMonth: Int,
    val recordedBy: String,
)

/** Body of `POST /areas`. */
data class CreateAreaInput(
    val cityId: CityId,
    val name: String,
    val boundary: List<GeoPoint>,
    val reason: String?,
)

/** Body of `PATCH /areas/{id}`: any field left null stays as it is. */
data class UpdateAreaInput(
    val name: String? = null,
    val status: String? = null,
    val boundary: List<GeoPoint>? = null,
    val reason: String? = null,
    val postcodes: List<String>? = null,
)

/** Area use cases (ops only). */
@Service
class AreaService(
    private val store: JdbcAvailability,
    private val context: DispatchContext,
    private val settings: SettingsService,
    private val audit: AuditLog,
) {
    /** Areas of a city (all cities when null) with their DSP-07 status. */
    @Transactional(readOnly = true)
    fun list(
        caller: AuthenticatedUser,
        cityId: CityId?,
    ): List<AreaDetailView> {
        context.requireOps(caller, OPS_ONLY)
        return store.areas(cityId).map(::detail)
    }

    /** `POST /areas`: creates an area as `PLANNED` (OPS-01: audited). */
    @Transactional
    fun create(
        caller: AuthenticatedUser,
        input: CreateAreaInput,
    ): AreaDetailView {
        context.requireOps(caller, OPS_ONLY)
        validBoundary(input.boundary)
        if (input.name.isBlank()) throw ValidationException("Please name the area.", mapOf("field" to "name"))
        val id = AreaId.new()
        store.insertArea(id, input.cityId, input.name.trim(), input.boundary)
        record(caller, id, input.cityId, "area.created", input.reason, null, "PLANNED")
        return detail(requireNotNull(store.area(id)))
    }

    /**
     * `PATCH /areas/{id}`: renames, redraws, opens or pauses an area (OPS-01: reason required for a status
     * change, audited). DSP-07: opening is refused until the area qualifies.
     *
     * @throws DomainException AREA_NOT_READY with `details.reasons` when DSP-07 isn't met
     */
    @Transactional
    fun update(
        caller: AuthenticatedUser,
        id: AreaId,
        input: UpdateAreaInput,
    ): AreaDetailView {
        context.requireOps(caller, OPS_ONLY)
        val area = store.area(id) ?: throw NotFoundException("Area", id)
        val status = input.status?.uppercase() ?: area.status
        if (status !in STATUSES) throw ValidationException("Status must be PLANNED, OPEN or PAUSED.", mapOf("field" to "status"))
        if (status != area.status &&
            input.reason.isNullOrBlank()
        ) {
            throw ValidationException("Please give a reason.", mapOf("field" to "reason"))
        }
        input.boundary?.let(::validBoundary)
        if (status == "OPEN" && area.status != "OPEN") {
            val check = check(area)
            if (!check.canOpen) {
                throw DomainException(
                    DispatchErrors.AREA_NOT_READY,
                    "This area can't open yet.",
                    mapOf(
                        "reasons" to check.reasons,
                    ),
                )
            }
        }
        store.updateArea(id, input.name?.trim()?.ifBlank { null } ?: area.name, status, input.boundary ?: area.boundary)
        input.postcodes?.let { store.setPostcodes(id, validPostcodes(it)) }
        record(caller, id, area.cityId, "area.updated", input.reason, area.status, status)
        return detail(requireNotNull(store.area(id)))
    }

    /** Records a brand's monthly order commitment to an area (DSP-07 input; OPS-01: audited). */
    @Transactional
    fun commit(
        caller: AuthenticatedUser,
        id: AreaId,
        brandId: BrandId,
        ordersPerMonth: Int,
        reason: String?,
    ): AreaDetailView {
        context.requireOps(caller, OPS_ONLY)
        val area = store.area(id) ?: throw NotFoundException("Area", id)
        if (ordersPerMonth <= 0) throw ValidationException("Orders a month must be above zero.", mapOf("field" to "ordersPerMonth"))
        store.saveCommitment(area.cityId, id, brandId, ordersPerMonth, caller.auditLabel())
        record(
            caller,
            id,
            area.cityId,
            "area.commitment",
            reason,
            null,
            mapOf(
                "brandId" to brandId.toString(),
                "ordersPerMonth" to ordersPerMonth,
            ),
        )
        return detail(requireNotNull(store.area(id)))
    }

    // DSP-07, with `area.openMinBrands` and `area.openMinOrdersPerBrandMonth` from Business settings.
    private fun check(area: AreaRow): AreaOpeningCheck =
        AreaOpening.check(
            store.commitments(area.id).map { it.ordersPerMonth },
            settings.number(SettingKey.AREA_OPEN_MIN_BRANDS, area.cityId),
            settings.number(SettingKey.AREA_OPEN_MIN_ORDERS_PER_BRAND_MONTH, area.cityId),
            context.assignableStockists(area.cityId).count { it.areaId == area.id },
        )

    private fun detail(area: AreaRow) =
        AreaDetailView(
            area.id,
            area.cityId,
            area.name,
            area.status,
            area.boundary,
            store.commitments(area.id).map(::commitment),
            check(area),
            store.postcodes(area.id),
        )

    // Indian PIN codes: six digits, the first not zero.
    private fun validPostcodes(codes: List<String>): List<String> {
        val cleaned = codes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        cleaned.firstOrNull { !PIN_CODE.matches(it) }?.let {
            throw ValidationException("\"$it\" isn't a PIN code. Use six digits, like 411045.", mapOf("field" to "postcodes"))
        }
        return cleaned.sorted()
    }

    private fun commitment(row: CommitmentRow) = CommitmentView(row.brandId, row.ordersPerMonth, row.recordedBy)

    private fun validBoundary(points: List<GeoPoint>) {
        if (points.distinct().size <
            MIN_CORNERS
        ) {
            throw ValidationException("Draw the area with at least three corners.", mapOf("field" to "boundary"))
        }
    }

    @Suppress("LongParameterList")
    private fun record(
        caller: AuthenticatedUser,
        id: AreaId,
        cityId: CityId,
        action: String,
        reason: String?,
        before: Any?,
        after: Any?,
    ) {
        audit.record(
            AuditEntry(AuditCategory.OPERATIONS, action, "Area", id.toString(), caller.auditLabel(), cityId, reason, before, after),
        )
    }

    private companion object {
        const val OPS_ONLY = "Only ops can manage areas."
        const val MIN_CORNERS = 3
        val STATUSES = setOf("PLANNED", "OPEN", "PAUSED")
        val PIN_CODE = Regex("[1-9][0-9]{5}")
    }
}
