// Moving an order part to another stockist, or sending it to ops when nobody can take it.
// Module: dispatch (module 5). Rules: DSP-02 (AssignmentFailed to the exceptions inbox), DSP-03 (skip
// the stockist and reassign to the next candidate), OPS-01 (overrides audited), OPS-03.

package com.microstock.dispatch.application

import com.microstock.dispatch.api.AssignmentFailed
import com.microstock.dispatch.api.DISPATCH_MODULE
import com.microstock.dispatch.api.StockistAssigned
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.domain.ScoreBreakdown
import com.microstock.dispatch.infrastructure.AssignmentRow
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.ReservationStatus
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Instant

/** Publishes the assignment events. */
@Component
class AssignmentEvents(
    private val assignments: JdbcAssignments,
    private val outbox: EventOutbox,
) {
    /** `StockistAssigned` once every live part of the order has a stockist (none provisional or failed). */
    fun publishAssigned(
        orderId: OrderId,
        reassigned: Boolean,
    ) {
        val live = assignments.liveForOrder(orderId)
        if (live.isEmpty() || live.any { it.status == AssignmentStatus.FAILED || it.status == AssignmentStatus.PROVISIONAL }) return
        val first = live.first()
        outbox.append(DISPATCH_MODULE, StockistAssigned(orderId, first.brandId, live.map { it.stockistId }, reassigned, first.cityId))
    }

    /** DSP-02 / DSP-03: `AssignmentFailed` for the order of [row]. */
    fun publishFailed(
        row: AssignmentRow,
        reason: String,
    ) {
        outbox.append(DISPATCH_MODULE, AssignmentFailed(row.orderId, row.brandId, reason, row.cityId))
    }
}

/** Moves order parts between stockists. */
@Component
class Reassigner(
    private val assignments: JdbcAssignments,
    private val finder: CandidateFinder,
    private val slots: SlotService,
    private val inventory: InventoryApi,
    private val inbox: ExceptionsInbox,
    private val events: AssignmentEvents,
    private val context: DispatchContext,
    private val objectMapper: ObjectMapper,
) {
    /**
     * DSP-03: gives [row]'s part to the best other candidate who holds all of it. After a missed pack
     * deadline the new stockist has until the slot starts; if that has passed, or nobody qualifies, the
     * part fails and goes to the ops exceptions inbox (DSP-02).
     *
     * @return the new assignment, or null when the part failed
     */
    fun reassign(
        row: AssignmentRow,
        reason: String,
        deadlineMissed: Boolean,
    ): AssignmentRow? {
        val slot = requireNotNull(assignments.findSlot(row.slotId))
        val deadline = if (deadlineMissed) slot.startsAt else row.packDeadline
        if (!deadline.isAfter(context.now())) return fail(row, "$reason; too late for anyone else to pack it", deadlineMissed)
        val lines = assignments.lines(row.id).associate { it.skuId to it.quantity }
        val busy = assignments.liveForOrder(row.orderId).map { it.stockistId }.toSet() + row.stockistId
        val next =
            finder
                .rank(row.cityId, row.areaId, slot, GeoPoint(row.dropLatitude, row.dropLongitude), lines.keys, exclude = busy)
                .firstOrNull { r -> lines.all { (sku, qty) -> (r.stock[sku] ?: 0) >= qty } }
                ?: return fail(row, "$reason; no other stockist in the area can pack it", deadlineMissed)
        return moveTo(row, next.stockist.id, "$reason (DSP-03)", AssignmentService.SYSTEM, next.scored.score, deadline)
    }

    /**
     * Moves the part to [target]: the stock hold moves first (INV-04, fails with INSUFFICIENT_STOCK if
     * the target can't hold it), the old row is closed as `REASSIGNED`, and a new row records the choice.
     * Open exceptions about the order's assignment are resolved.
     */
    @Suppress("LongParameterList")
    fun moveTo(
        row: AssignmentRow,
        target: StockistId,
        reason: String,
        actor: String,
        score: ScoreBreakdown?,
        deadline: Instant,
    ): AssignmentRow {
        val hold =
            inventory.reservationsForOrder(row.orderId).firstOrNull {
                it.stockistId == row.stockistId && it.status in setOf(ReservationStatus.ACTIVE, ReservationStatus.CONFIRMED)
            }
        if (hold != null) inventory.moveReservation(hold.id, target, "Moved to another stockist: $reason")
        assignments.updateStatus(row.id, AssignmentStatus.REASSIGNED, reason)
        val status = if (row.status == AssignmentStatus.PROVISIONAL) AssignmentStatus.PROVISIONAL else AssignmentStatus.ASSIGNED
        val moved =
            row.copy(
                id = UuidV7.next(),
                stockistId = target,
                status = status,
                packDeadline = deadline,
                scoreTotal = score?.total,
                scoreBreakdownJson = score?.let(objectMapper::writeValueAsString) ?: "{}",
                assignedBy = actor,
                reason = reason,
            )
        assignments.insert(moved, assignments.lines(row.id))
        inbox.resolveFor(FIXED_BY_MOVE, ORDER, row.orderId.toString(), "Moved to ${context.stockist(target)?.displayName}: $reason", actor)
        if (status == AssignmentStatus.ASSIGNED) events.publishAssigned(row.orderId, reassigned = true)
        return moved
    }

    // DSP-02: nobody can take the part; ops decide (pick a stockist or cancel and refund).
    private fun fail(
        row: AssignmentRow,
        reason: String,
        deadlineMissed: Boolean,
    ): AssignmentRow? {
        assignments.updateStatus(row.id, AssignmentStatus.FAILED, reason)
        events.publishFailed(row, reason)
        val slot = assignments.findSlot(row.slotId)
        val kind = if (deadlineMissed) ExceptionKind.PACK_DEADLINE_MISSED else ExceptionKind.ASSIGNMENT_FAILED
        inbox.raise(
            NewException(
                cityId = row.cityId,
                kind = kind,
                module = DISPATCH_MODULE,
                referenceType = ORDER,
                referenceId = row.orderId.toString(),
                orderId = row.orderId,
                title = "${row.orderCode} · ${row.brandName}",
                detail = "${row.dropLabel} · ${context.stockist(row.stockistId)?.displayName ?: "Stockist"}: $reason",
                dueAt = slot?.startsAt,
                suggestedAction = "REASSIGN",
                suggestedLabel = "Pick another stockist",
                data = mapOf("assignmentId" to row.id.toString(), "part" to row.part, "stockistId" to row.stockistId.toString()),
            ),
        )
        return null
    }

    private companion object {
        const val ORDER = "Order"
        val FIXED_BY_MOVE = setOf(ExceptionKind.ASSIGNMENT_FAILED, ExceptionKind.PACK_DEADLINE_MISSED)
    }
}
