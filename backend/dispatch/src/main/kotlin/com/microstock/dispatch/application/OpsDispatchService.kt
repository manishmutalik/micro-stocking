// What ops do on the dispatch board (design O3): see a slot's trips, plan them, and move orders between
// stockists. Module: dispatch (module 5). Rules: DSP-03, DSP-04, DSP-06, OPS-01 (reason + audit).

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.domain.TripStatus
import com.microstock.dispatch.infrastructure.AssignmentRow
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.JdbcTrips
import com.microstock.dispatch.infrastructure.SlotRow
import com.microstock.dispatch.infrastructure.TripRow
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** A slot on the board. */
data class SlotView(
    val id: UUID,
    val date: LocalDate,
    val windowStart: LocalTime,
    val windowEnd: LocalTime,
    val kind: String,
    val startsAt: Instant,
    val planAt: Instant,
    val plannedAt: Instant?,
    val orders: Int,
    val packed: Int,
)

/**
 * A trip on the board. [column] is the design O3 column: `PACKING` (orders still being packed), `READY`
 * (planned or plannable, not booked), `BOOKED`, `PICKED_UP`, `DELIVERED` or `FAILED`.
 *
 * @property id null for a trip that is only previewed (the slot isn't planned yet)
 */
data class BoardTripView(
    val id: UUID?,
    val tripCode: String?,
    val column: String,
    val stockistId: StockistId,
    val stockistName: String,
    val areaName: String,
    val carrierCode: String?,
    val drops: Int,
    val orders: List<String>,
    val pricePaise: Long?,
)

/**
 * A slot's dispatch board.
 *
 * @property carrierShares DSP-06: each carrier's share of the city's trips over the last 7 days, in basis points
 * @property maxShareBps `carrier.maxSharePct`
 */
data class SlotBoardView(
    val slot: SlotView,
    val trips: List<BoardTripView>,
    val carrierShares: Map<String, Int>,
    val maxShareBps: Int,
    val unassigned: List<String>,
)

/** A stockist ops can move orders to (approved, not suspended). */
data class StockistOptionView(
    val id: StockistId,
    val name: String,
    val areaId: AreaId,
)

/** One assignment in an order's dispatch history, with its DSP-01 score breakdown. */
data class AssignmentView(
    val id: UUID,
    val part: Int,
    val stockistId: StockistId,
    val stockistName: String,
    val status: String,
    val packDeadline: Instant,
    val scoreTotal: Double?,
    val scoreBreakdown: Map<String, Any?>,
    val assignedBy: String,
    val reason: String?,
    val packPhotoKey: String?,
    val packedAt: Instant?,
    val createdAt: Instant?,
)

/** Ops dispatch use cases. */
@Service
class OpsDispatchService(
    private val assignments: JdbcAssignments,
    private val trips: JdbcTrips,
    private val tripService: TripService,
    private val reassigner: Reassigner,
    private val areas: com.microstock.shared.api.geo.AreaLocator,
    private val context: DispatchContext,
    private val audit: AuditLog,
    private val objectMapper: ObjectMapper,
) {
    /** The city's slots on [date] (today when null). */
    @Transactional(readOnly = true)
    fun slots(
        caller: AuthenticatedUser,
        cityId: CityId,
        date: LocalDate?,
    ): List<SlotView> {
        context.requireOps(caller, OPS_ONLY)
        return assignments.slotsOn(cityId, date ?: context.today(cityId)).map(::slotView)
    }

    /** `GET /slots/{id}/trips`: the slot's trips, planned or previewed, in board columns (design O3). */
    @Transactional(readOnly = true)
    fun board(
        caller: AuthenticatedUser,
        slotId: UUID,
    ): SlotBoardView {
        context.requireOps(caller, OPS_ONLY)
        val slot = assignments.findSlot(slotId) ?: throw NotFoundException("Slot", slotId)
        val live = assignments.liveInSlot(slot.id)
        val planned = trips.forSlot(slot.id).map(::tripView)
        val packing = packingCards(live)
        val preview = previewCards(slot, live)
        val counts = tripService.carrierTripsLast7Days(slot.cityId, context.now())
        val total = counts.values.sum()
        return SlotBoardView(
            slotView(slot),
            packing + preview + planned,
            counts.mapValues { (_, n) -> if (total == 0) 0 else n * FULL_BPS / total },
            context.maxCarrierShareBps(slot.cityId),
            live.filter { it.status == AssignmentStatus.FAILED }.map { it.orderCode },
        )
    }

    // Parts still being packed, one card per stockist and drop area.
    private fun packingCards(live: List<AssignmentRow>): List<BoardTripView> =
        live
            .filter { it.status == AssignmentStatus.ASSIGNED }
            .groupBy { it.stockistId to it.areaId }
            .map { (key, parts) ->
                val drops = parts.map { it.dropKey }.distinct().size
                BoardTripView(
                    null,
                    null,
                    "PACKING",
                    key.first,
                    name(key.first),
                    area(key.second),
                    null,
                    drops,
                    parts.map { it.orderCode },
                    null,
                )
            }

    // Trips the planner would make now from the packed parts (not saved until the slot is planned).
    private fun previewCards(
        slot: SlotRow,
        live: List<AssignmentRow>,
    ): List<BoardTripView> =
        tripService.preview(slot).map { p ->
            val codes = p.drops.flatMap { d -> d.parts.mapNotNull { pp -> live.firstOrNull { it.id == pp.assignmentId }?.orderCode } }
            val stockist = StockistId(p.stockistId)
            BoardTripView(
                null,
                null,
                "READY",
                stockist,
                name(stockist),
                area(AreaId(p.dropAreaId)),
                p.carrierCode,
                p.drops.size,
                codes,
                null,
            )
        }

    /** DSP-04: plans the slot's packed orders into trips now (OPS-01: audited). */
    @Transactional
    fun plan(
        caller: AuthenticatedUser,
        slotId: UUID,
    ): SlotBoardView {
        context.requireOps(caller, OPS_ONLY)
        val slot = assignments.findSlot(slotId) ?: throw NotFoundException("Slot", slotId)
        val created = tripService.planSlot(slot.id)
        audit.record(
            AuditEntry(
                AuditCategory.OPERATIONS,
                "slot.planned",
                "Slot",
                slot.id.toString(),
                caller.auditLabel(),
                slot.cityId,
                "Planned from the dispatch board",
                after =
                    mapOf(
                        "trips" to created.size,
                    ),
            ),
        )
        return board(caller, slotId)
    }

    /**
     * `POST /assignments/{orderId}/override`: moves an order part to [stockistId] (OPS-01: [reason] is
     * required and audited). The stock hold moves with it; the target must hold every item.
     *
     * @param part which part, when the order is split (DSP-02); the failed or only part by default
     * @throws ValidationException without a reason, or for an unknown or unassignable stockist
     * @throws DomainException ASSIGNMENT_CLOSED when the part is already packed
     */
    @Transactional
    fun override(
        caller: AuthenticatedUser,
        orderId: OrderId,
        stockistId: StockistId,
        part: Int?,
        reason: String?,
    ): List<AssignmentView> {
        context.requireOps(caller, OPS_ONLY)
        if (reason.isNullOrBlank()) throw ValidationException("Please give a reason for moving this order.", mapOf("field" to "reason"))
        val row = partToMove(orderId, part)
        if (row.status == AssignmentStatus.PACKED) throw DomainException(DispatchErrors.ASSIGNMENT_CLOSED, "This part is already packed.")
        requireAssignable(stockistId, row.cityId)
        val slot = requireNotNull(assignments.findSlot(row.slotId))
        // An overdue part gets a minute's grace (never past the slot start) so the deadline job doesn't move it straight on.
        val deadline = maxOf(row.packDeadline, minOf(slot.startsAt, context.now().plus(Duration.ofMinutes(1))))
        reassigner.moveTo(row, stockistId, "Ops override: ${reason.trim()}", caller.auditLabel(), null, deadline)
        val before = mapOf("stockistId" to row.stockistId.toString())
        val after = mapOf("stockistId" to stockistId.toString())
        audit.record(
            AuditEntry(
                AuditCategory.OPERATIONS,
                "assignment.override",
                "Order",
                orderId.toString(),
                caller.auditLabel(),
                row.cityId,
                reason.trim(),
                before,
                after,
            ),
        )
        return history(caller, orderId)
    }

    // The named part, else the part that failed, else the order's only part.
    private fun partToMove(
        orderId: OrderId,
        part: Int?,
    ): AssignmentRow {
        val live = assignments.liveForOrder(orderId, forUpdate = true)
        val row =
            when {
                part != null -> live.firstOrNull { it.part == part }
                else -> live.firstOrNull { it.status == AssignmentStatus.FAILED } ?: live.singleOrNull()
            }
        return row ?: throw NotFoundException("Order assignment", orderId)
    }

    private fun requireAssignable(
        stockistId: StockistId,
        cityId: CityId,
    ) {
        val target = context.stockist(stockistId)
        if (target == null || !context.isAssignable(stockistId) || target.cityId != cityId) {
            throw ValidationException("That stockist can't take orders.", mapOf("field" to "stockistId"))
        }
    }

    /** `GET /dispatch/stockists`: the city's stockists who can take orders now (IDN-02). */
    @Transactional(readOnly = true)
    fun assignable(
        caller: AuthenticatedUser,
        cityId: CityId,
    ): List<StockistOptionView> {
        context.requireOps(caller, OPS_ONLY)
        return context.assignableStockists(cityId).map { StockistOptionView(it.id, it.displayName, it.areaId) }.sortedBy { it.name }
    }

    /** Every assignment of an order with its score breakdown (DSP-01), oldest first. */
    @Transactional(readOnly = true)
    fun history(
        caller: AuthenticatedUser,
        orderId: OrderId,
    ): List<AssignmentView> {
        context.requireOps(caller, OPS_ONLY)
        return assignments.historyForOrder(orderId).map(::assignmentView)
    }

    private fun slotView(slot: SlotRow): SlotView {
        val live = assignments.liveInSlot(slot.id).filter { it.status != AssignmentStatus.PROVISIONAL }
        return SlotView(
            slot.id,
            slot.date,
            slot.windowStart,
            slot.windowEnd,
            slot.kind,
            slot.startsAt,
            slot.planAt,
            slot.plannedAt,
            live
                .map {
                    it.orderId
                }.distinct()
                .size,
            live.count {
                it.status ==
                    AssignmentStatus.PACKED
            },
        )
    }

    private fun tripView(trip: TripRow): BoardTripView {
        val drops = trips.drops(trip.id)
        val codes = drops.flatMap { d -> d.assignmentIds.mapNotNull { assignments.find(it)?.orderCode } }
        val column = if (trip.status == TripStatus.PLANNED) "READY" else trip.status.name
        return BoardTripView(
            trip.id.value,
            trip.tripCode,
            column,
            trip.stockistId,
            name(trip.stockistId),
            area(trip.dropAreaId),
            trip.carrierCode,
            drops.size,
            codes,
            trip.pricePaise ?: trip.quotePaise,
        )
    }

    private fun assignmentView(row: AssignmentRow): AssignmentView {
        @Suppress("UNCHECKED_CAST")
        val breakdown = objectMapper.readValue(row.scoreBreakdownJson, Map::class.java) as Map<String, Any?>
        return AssignmentView(
            row.id,
            row.part,
            row.stockistId,
            name(row.stockistId),
            row.status.name,
            row.packDeadline,
            row.scoreTotal,
            breakdown,
            row.assignedBy,
            row.reason,
            row.packPhotoKey,
            row.packedAt,
            row.createdAt,
        )
    }

    private fun name(id: StockistId) = context.stockist(id)?.displayName ?: "Stockist"

    private fun area(id: com.microstock.shared.api.ids.AreaId) = areas.area(id)?.name ?: ""

    private companion object {
        const val OPS_ONLY = "Only ops can use the dispatch board."
        const val FULL_BPS = 10_000
    }
}
