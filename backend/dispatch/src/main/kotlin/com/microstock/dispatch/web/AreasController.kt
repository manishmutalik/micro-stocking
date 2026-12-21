// Area management for the ops console (`areas`): create, open or pause areas, record brand commitments.
// Module: dispatch (module 5). Rules: DSP-07, OPS-01.

package com.microstock.dispatch.web

import com.microstock.dispatch.application.AreaDetailView
import com.microstock.dispatch.application.AreaService
import com.microstock.dispatch.application.CreateAreaInput
import com.microstock.dispatch.application.UpdateAreaInput
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Body of `POST /areas/{id}/commitments`. */
data class CommitmentBody(
    val brandId: UUID,
    val ordersPerMonth: Int,
    val reason: String? = null,
)

/** Areas (ops only). */
@RestController
@RequestMapping("/api/v1/areas")
class AreasController(
    private val areas: AreaService,
) {
    /** Areas with their boundaries, commitments and DSP-07 opening check. */
    @GetMapping
    fun list(
        @RequestParam(required = false) cityId: UUID?,
    ): List<AreaDetailView> = areas.list(CurrentUser.require(), cityId?.let(::CityId))

    /** Creates an area as `PLANNED`. */
    @PostMapping
    fun create(
        @RequestBody body: CreateAreaInput,
    ): AreaDetailView = areas.create(CurrentUser.require(), body)

    /** Renames, redraws, opens (DSP-07) or pauses an area. */
    @PatchMapping("/{areaId}")
    fun update(
        @PathVariable areaId: UUID,
        @RequestBody body: UpdateAreaInput,
    ): AreaDetailView = areas.update(CurrentUser.require(), AreaId(areaId), body)

    /** Records a brand's monthly order commitment to the area. */
    @PostMapping("/{areaId}/commitments")
    fun commit(
        @PathVariable areaId: UUID,
        @RequestBody body: CommitmentBody,
    ): AreaDetailView = areas.commit(CurrentUser.require(), AreaId(areaId), BrandId(body.brandId), body.ordersPerMonth, body.reason)
}
