// The stockist's pick list, item scans, pack photo and "can't fulfil" (stockist app `pack`, design K3).
// Module: dispatch (module 5). Rules: STK-03 (wrong batch or short-dated unit blocked with a one-line
// reason, via inventory), INV-01 (pack photo), DSP-03 (can't fulfil → next candidate), IDN-03.

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DISPATCH_MODULE
import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.api.OrderPacked
import com.microstock.dispatch.domain.AssignmentStatus
import com.microstock.dispatch.infrastructure.AssignmentRow
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.PickCheck
import com.microstock.inventory.api.ReservationStatus
import com.microstock.inventory.api.ReservationSummary
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * One order part on the pick list.
 *
 * @property packDeadline when it must be packed (DSP-04)
 * @property lines what to pack, with the batches to take, earliest expiry first (INV-03)
 */
data class PickListOrderView(
    val assignmentId: UUID,
    val orderCode: String,
    val brandName: String,
    val channel: String,
    val status: String,
    val slotId: UUID,
    val packDeadline: Instant,
    val instructions: String?,
    val lines: List<PickLineView>,
    val packedAt: Instant?,
)

/** One SKU to pack, and which batches to take it from. */
data class PickLineView(
    val skuId: SkuId,
    val name: String,
    val packSize: String,
    val quantity: Int,
    val batches: List<PickBatchView>,
)

/** Units to take from one batch. */
data class PickBatchView(
    val batchNumber: String,
    val expiryDate: LocalDate,
    val quantity: Int,
)

/** Pick list, scans, packing and "can't fulfil". */
@Service
class PackService(
    private val assignments: JdbcAssignments,
    private val inventory: InventoryApi,
    private val reassigner: Reassigner,
    private val trips: TripService,
    private val context: DispatchContext,
    private val outbox: EventOutbox,
) {
    /**
     * `GET /stockists/{id}/pick-list?slot=`: the stockist's paid orders to pack (and packed ones) for one
     * slot, or for every slot of [date] (today and tomorrow when null, so orders placed after the
     * cut-off can be packed ahead), with channel and packing instructions.
     */
    @Transactional(readOnly = true)
    fun pickList(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        slotId: UUID?,
        date: LocalDate?,
    ): List<PickListOrderView> {
        val stockist = context.stockistFor(caller, stockistId)
        val day = date ?: context.today(stockist.cityId)
        val zone = context.zone(stockist.cityId)
        val from = day.atStartOfDay(zone).toInstant()
        val until = day.plusDays(if (date == null) 2 else 1).atStartOfDay(zone).toInstant()
        return assignments
            .forStockist(stockistId, setOf(AssignmentStatus.ASSIGNED, AssignmentStatus.PACKED), from, until)
            .filter { slotId == null || it.slotId == slotId }
            .map { view(it) }
    }

    /** STK-03: checks one scanned unit against the part's stock hold (wrong SKU, wrong batch, short-dated). */
    @Transactional(readOnly = true)
    fun scan(
        caller: AuthenticatedUser,
        assignmentId: UUID,
        skuId: SkuId,
        batchNumber: String,
    ): PickCheck {
        val row = open(caller, assignmentId)
        return inventory.checkPick(holdOf(row).id, skuId, batchNumber)
    }

    /**
     * Marks the part packed: the pack photo (INV-01) is attached, the reserved units are picked off the
     * shelf, and when every part of the order is packed `OrderPacked` is published. An express order, or
     * a part packed after its slot was planned, gets its trip straight away (DSP-04). Packing twice is
     * harmless.
     */
    @Transactional
    fun packed(
        caller: AuthenticatedUser,
        assignmentId: UUID,
        photoKey: String?,
    ): PickListOrderView {
        val row = mine(caller, assignmentId, forUpdate = true)
        if (row.status == AssignmentStatus.PACKED) return view(row)
        if (row.status != AssignmentStatus.ASSIGNED) throw closed()
        // INV-01: a stockist attaches their own photo; ops (packing on someone's behalf) any stored one.
        val owner = if (caller.hasRole(Role.OPS)) null else caller.stockistId
        if (photoKey.isNullOrBlank() || !inventory.photoAttachable(owner, photoKey)) {
            throw ValidationException("Please take a photo of the sealed pack first.", mapOf("field" to "photoKey"))
        }
        inventory.pick(holdOf(row).id, caller.auditLabel(), photoKey)
        assignments.markPacked(row.id, photoKey, context.now())
        val live = assignments.liveForOrder(row.orderId)
        if (live.all { it.status == AssignmentStatus.PACKED }) {
            outbox.append(DISPATCH_MODULE, OrderPacked(row.orderId, row.brandId, row.cityId))
        }
        trips.planLatePart(row.slotId)
        return view(requireNotNull(assignments.find(row.id)))
    }

    /** DSP-03: the stockist can't fulfil the part; it goes to the next candidate (or to ops). */
    @Transactional
    fun cantFulfil(
        caller: AuthenticatedUser,
        assignmentId: UUID,
        reason: String?,
    ) {
        val row = open(caller, assignmentId, forUpdate = true)
        reassigner.reassign(
            row,
            "Stockist couldn't fulfil" + (reason?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""),
            deadlineMissed = false,
        )
    }

    private fun mine(
        caller: AuthenticatedUser,
        id: UUID,
        forUpdate: Boolean = false,
    ): AssignmentRow {
        val row = assignments.find(id, forUpdate)
        if (row == null || !caller.canAccessStockist(row.stockistId)) throw NotFoundException("Order to pack", id)
        return row
    }

    private fun open(
        caller: AuthenticatedUser,
        id: UUID,
        forUpdate: Boolean = false,
    ): AssignmentRow = mine(caller, id, forUpdate).also { if (it.status != AssignmentStatus.ASSIGNED) throw closed() }

    private fun closed() = DomainException(DispatchErrors.ASSIGNMENT_CLOSED, "This order is no longer yours to pack.")

    private fun holdOf(row: AssignmentRow): ReservationSummary =
        inventory.reservationsForOrder(row.orderId).lastOrNull {
            it.stockistId == row.stockistId &&
                it.status in setOf(ReservationStatus.CONFIRMED, ReservationStatus.PICKED, ReservationStatus.ACTIVE)
        } ?: throw closed()

    private fun view(row: AssignmentRow): PickListOrderView {
        val hold = runCatching { holdOf(row) }.getOrNull()
        val lines =
            assignments.lines(row.id).map { line ->
                val batches =
                    hold?.lines.orEmpty().filter { it.skuId == line.skuId }.map {
                        PickBatchView(
                            it.batchNumber,
                            it.expiryDate,
                            it.quantity,
                        )
                    }
                PickLineView(line.skuId, line.name, line.packSize, line.quantity, batches)
            }
        return PickListOrderView(
            row.id,
            row.orderCode,
            row.brandName,
            row.channel,
            row.status.name,
            row.slotId,
            row.packDeadline,
            row.instructions,
            lines,
            row.packedAt,
        )
    }
}
