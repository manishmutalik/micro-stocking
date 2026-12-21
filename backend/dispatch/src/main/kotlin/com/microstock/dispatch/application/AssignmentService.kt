// Choosing, confirming and changing which stockist packs each order. Module: dispatch (module 5).
// Rules: DSP-01 (choice and score breakdown), DSP-02 (split across the fewest stockists, or
// AssignmentFailed), DSP-03 (can't fulfil / missed deadline → next candidate), IDN-02, OPS-01.

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.api.OrderPlan
import com.microstock.dispatch.api.OrderPlanPart
import com.microstock.dispatch.api.OrderPlanRequest
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.domain.ScoreBreakdown
import com.microstock.dispatch.domain.SplitPlanner
import com.microstock.dispatch.infrastructure.AssignmentLineRow
import com.microstock.dispatch.infrastructure.AssignmentRow
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.SlotRow
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate
import java.time.LocalTime

/** Assignment use cases that run without a person: checkout planning, payment, cancellation. */
@Service
class AssignmentService(
    private val assignments: JdbcAssignments,
    private val finder: CandidateFinder,
    private val slots: SlotService,
    private val reassigner: Reassigner,
    private val events: AssignmentEvents,
    private val context: DispatchContext,
    private val objectMapper: ObjectMapper,
) {
    /**
     * DSP-01 / DSP-02: plans who packs a new order (see [com.microstock.dispatch.api.DispatchApi.planOrder]).
     * The choice is stored as `PROVISIONAL` with its score breakdown until the order is paid.
     */
    @Transactional
    fun plan(request: OrderPlanRequest): OrderPlan {
        assignments.liveForOrder(request.orderId).takeIf { it.isNotEmpty() }?.let { return planOf(it) }
        val slot = slots.slotFor(request.cityId, request.slotDate, request.windowStart, request.windowEnd, request.expressDelivery)
        val wanted = request.lines.groupBy { it.skuId }.mapValues { (_, l) -> l.sumOf { it.quantity } }
        val ranked = finder.rank(request.cityId, request.areaId, slot, request.location, wanted.keys)
        val parts =
            SplitPlanner.plan(
                wanted.mapKeys { it.key.value },
                ranked.map { it.stockist.id.value },
                ranked.associate { r -> r.stockist.id.value to r.stock.mapKeys { it.key.value } },
            ) ?: throw DomainException(
                DispatchErrors.NO_STOCKIST,
                "Some items just sold out near you. Please lower the quantity or try again later.",
            )
        val byStockist = ranked.associateBy { it.stockist.id.value }
        parts.forEachIndexed { i, part ->
            val chosen = requireNotNull(byStockist[part.stockistId])
            val lines =
                request.lines
                    .filter {
                        it.skuId.value in part.lines.keys
                    }.map { AssignmentLineRow(it.skuId, it.name, it.packSize, it.quantity) }
            val why = if (parts.size == 1) "Best score in the area (DSP-01)" else "Split across ${parts.size} stockists (DSP-02)"
            assignments.insert(newRow(request, i + 1, chosen.stockist.id, slot, chosen.scored.score, why), lines)
        }
        return planOf(assignments.liveForOrder(request.orderId))
    }

    /**
     * The order was paid: provisional parts become assigned and `StockistAssigned` is published. A part
     * whose stockist was suspended meanwhile is moved to the next candidate first (DSP-03, IDN-02).
     */
    @Transactional
    fun orderPaid(orderId: OrderId) {
        val live = assignments.liveForOrder(orderId, forUpdate = true)
        if (live.isEmpty() || live.none { it.status == AssignmentStatus.PROVISIONAL }) return
        live.filter { it.status == AssignmentStatus.PROVISIONAL }.forEach { row ->
            assignments.updateStatus(row.id, AssignmentStatus.ASSIGNED, null)
            if (!context.isAssignable(row.stockistId)) {
                reassigner.reassign(row.copy(status = AssignmentStatus.ASSIGNED), "Stockist no longer available", deadlineMissed = false)
            }
        }
        events.publishAssigned(orderId, reassigned = false)
    }

    /** The order was cancelled: its parts are closed (inventory releases the stock itself). */
    @Transactional
    fun orderCancelled(orderId: OrderId) {
        assignments.liveForOrder(orderId, forUpdate = true).forEach {
            assignments.updateStatus(it.id, AssignmentStatus.CANCELLED, "Order cancelled")
        }
    }

    /**
     * The customer rescheduled: parts move to the new slot; a stockist who isn't available that day, or
     * is full, hands the part to the next candidate (DSP-03).
     */
    @Transactional
    fun rescheduled(
        orderId: OrderId,
        date: LocalDate,
        windowStart: LocalTime,
        windowEnd: LocalTime,
    ) {
        val live = assignments.liveForOrder(orderId, forUpdate = true)
        if (live.isEmpty()) return
        val slot = slots.slotFor(live.first().cityId, date, windowStart, windowEnd, express = false)
        live.forEach { row ->
            assignments.moveToSlot(row.id, slot.id, slots.packDeadline(slot))
            val stockist = context.stockist(row.stockistId)
            val fits =
                stockist != null &&
                    context.availabilityOf(stockist).let {
                        it.availableOn(date) && it.hasCapacity(assignments.countInSlot(row.stockistId, slot.id) - 1)
                    }
            if (!fits && row.status == AssignmentStatus.ASSIGNED) {
                reassigner.reassign(requireNotNull(assignments.find(row.id)), "Not available on the new day", deadlineMissed = false)
            }
        }
        events.publishAssigned(orderId, reassigned = true)
    }

    @Suppress("LongParameterList")
    private fun newRow(
        request: OrderPlanRequest,
        part: Int,
        stockistId: StockistId,
        slot: SlotRow,
        score: ScoreBreakdown,
        reason: String,
    ) = AssignmentRow(
        id = UuidV7.next(),
        cityId = request.cityId,
        orderId = request.orderId,
        part = part,
        stockistId = stockistId,
        slotId = slot.id,
        areaId = request.areaId,
        brandId = request.brandId,
        brandName = request.brandName,
        channel = request.channel,
        orderCode = request.orderCode,
        orderValuePaise = request.orderValuePaise,
        dropKey = request.dropKey,
        dropLabel = request.dropLabel,
        dropLatitude = request.location.latitude,
        dropLongitude = request.location.longitude,
        instructions = request.instructions,
        status = AssignmentStatus.PROVISIONAL,
        packDeadline = slots.packDeadline(slot),
        scoreTotal = score.total,
        scoreBreakdownJson = objectMapper.writeValueAsString(score),
        assignedBy = SYSTEM,
        reason = reason,
    )

    private fun planOf(rows: List<AssignmentRow>) =
        OrderPlan(
            rows.map { row ->
                OrderPlanPart(row.stockistId, assignments.lines(row.id).associate { SkuId(it.skuId.value) to it.quantity })
            },
        )

    companion object {
        /** Actor recorded for choices dispatch makes on its own. */
        const val SYSTEM = "system:dispatch"
    }
}
