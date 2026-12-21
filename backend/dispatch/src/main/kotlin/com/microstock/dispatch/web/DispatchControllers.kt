// REST endpoints of the dispatch module (module 5): the stockist's availability, pick list, packing and
// pickups (stockist app K3, K4, K5), and the ops dispatch board and assignment overrides (design O3).
// Rules: DSP-01, DSP-03, DSP-04, STK-01 (pack submits are safe to retry with an Idempotency-Key),
// STK-03, OPS-01, IDN-03.

package com.microstock.dispatch.web

import com.microstock.dispatch.application.AssignmentView
import com.microstock.dispatch.application.AvailabilityInput
import com.microstock.dispatch.application.AvailabilityView
import com.microstock.dispatch.application.OpsDispatchService
import com.microstock.dispatch.application.PackService
import com.microstock.dispatch.application.PickListOrderView
import com.microstock.dispatch.application.PickupView
import com.microstock.dispatch.application.SlotBoardView
import com.microstock.dispatch.application.SlotView
import com.microstock.dispatch.application.StockistDispatchService
import com.microstock.dispatch.application.StockistOptionView
import com.microstock.inventory.api.PickCheck
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.idempotency.IdempotencyService
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.util.UUID

/** Body of `POST /packs/{id}/scan`: the scanned SKU and the batch printed on the unit. */
data class ScanBody(
    val skuId: UUID,
    val batchNumber: String,
)

/** Body of `POST /packs/{id}/packed`: the key of the sealed-pack photo from `POST /stock-photos`. */
data class PackedBody(
    val photoKey: String?,
)

/** Body of `POST /packs/{id}/cant-fulfil`. */
data class CantFulfilBody(
    val reason: String? = null,
)

/** Body of `POST /assignments/{orderId}/override` (OPS-01: a reason is required). */
data class OverrideBody(
    val stockistId: UUID,
    val part: Int? = null,
    val reason: String?,
)

/** The stockist's side of dispatch. */
@RestController
@RequestMapping("/api/v1")
class StockistDispatchController(
    private val stockists: StockistDispatchService,
    private val packs: PackService,
    private val idempotency: IdempotencyService,
) {
    /** The stockist's packing days, hours, orders per slot and leave (design K5). */
    @GetMapping("/stockists/{stockistId}/availability")
    fun availability(
        @PathVariable stockistId: UUID,
    ): AvailabilityView = stockists.availability(CurrentUser.require(), StockistId(stockistId))

    /** DSP-01: sets the stockist's availability (the stockist or ops). */
    @PutMapping("/stockists/{stockistId}/availability")
    fun setAvailability(
        @PathVariable stockistId: UUID,
        @RequestBody body: AvailabilityInput,
    ): AvailabilityView = stockists.setAvailability(CurrentUser.require(), StockistId(stockistId), body)

    /** Orders to pack for a slot (or every slot of the day), with channel and packing instructions. */
    @GetMapping("/stockists/{stockistId}/pick-list")
    fun pickList(
        @PathVariable stockistId: UUID,
        @RequestParam(required = false) slot: UUID?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
    ): List<PickListOrderView> = packs.pickList(CurrentUser.require(), StockistId(stockistId), slot, date)

    /** The day's pickups with their QR codes and orders (design K4). */
    @GetMapping("/stockists/{stockistId}/pickups")
    fun pickups(
        @PathVariable stockistId: UUID,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
    ): List<PickupView> = stockists.pickups(CurrentUser.require(), StockistId(stockistId), date)

    /** STK-03: checks a scanned unit; a wrong item, wrong batch or short-dated unit is refused with one line. */
    @PostMapping("/packs/{assignmentId}/scan")
    fun scan(
        @PathVariable assignmentId: UUID,
        @RequestBody body: ScanBody,
    ): PickCheck = packs.scan(CurrentUser.require(), assignmentId, SkuId(body.skuId), body.batchNumber)

    /** Marks the order packed with its sealed-pack photo. Send an `Idempotency-Key` (STK-01). */
    @PostMapping("/packs/{assignmentId}/packed")
    fun packed(
        @PathVariable assignmentId: UUID,
        @RequestBody body: PackedBody,
        @RequestHeader(IdempotencyService.HEADER, required = false) key: String?,
    ): PickListOrderView {
        val caller = CurrentUser.require()
        if (key.isNullOrBlank()) return packs.packed(caller, assignmentId, body.photoKey)
        return idempotency.execute(
            "dispatch.packed",
            key,
            IdempotencyService.fingerprint(caller.stockistId ?: caller.userId, assignmentId, body),
            PickListOrderView::class.java,
        ) { packs.packed(caller, assignmentId, body.photoKey) }
    }

    /** DSP-03: "can't fulfil": the order goes to the next stockist. */
    @PostMapping("/packs/{assignmentId}/cant-fulfil")
    fun cantFulfil(
        @PathVariable assignmentId: UUID,
        @RequestBody(required = false) body: CantFulfilBody?,
    ): ResponseEntity<Void> {
        packs.cantFulfil(CurrentUser.require(), assignmentId, body?.reason)
        return ResponseEntity.noContent().build()
    }
}

/** The ops side of dispatch (design O3). */
@RestController
@RequestMapping("/api/v1")
class OpsDispatchController(
    private val ops: OpsDispatchService,
) {
    /** A city's delivery slots on a date (today when absent). */
    @GetMapping("/slots")
    fun slots(
        @RequestParam cityId: UUID,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
    ): List<SlotView> = ops.slots(CurrentUser.require(), CityId(cityId), date)

    /** The trip plan for a slot before carriers are booked, and the trips' progress after. */
    @GetMapping("/slots/{slotId}/trips")
    fun trips(
        @PathVariable slotId: UUID,
    ): SlotBoardView = ops.board(CurrentUser.require(), slotId)

    /** DSP-04: plans the slot's packed orders into trips now. */
    @PostMapping("/slots/{slotId}/plan")
    fun plan(
        @PathVariable slotId: UUID,
    ): SlotBoardView = ops.plan(CurrentUser.require(), slotId)

    /** An order's assignments (every choice and move) with their DSP-01 score breakdowns. */
    @GetMapping("/assignments/{orderId}")
    fun history(
        @PathVariable orderId: UUID,
    ): List<AssignmentView> = ops.history(CurrentUser.require(), OrderId(orderId))

    /** The stockists of a city who can take orders now, for the override and reassign pickers. */
    @GetMapping("/dispatch/stockists")
    fun assignable(
        @RequestParam cityId: UUID,
    ): List<StockistOptionView> = ops.assignable(CurrentUser.require(), CityId(cityId))

    /** Moves an order (or one part of a split order) to another stockist (OPS-01). */
    @PostMapping("/assignments/{orderId}/override")
    fun override(
        @PathVariable orderId: UUID,
        @RequestBody body: OverrideBody,
    ): List<AssignmentView> = ops.override(CurrentUser.require(), OrderId(orderId), StockistId(body.stockistId), body.part, body.reason)
}
