// Guided stock counts: start, count item by item, submit. Module: inventory (module 3).
// Rules: INV-08 (differences become adjustment movements and count against accuracy), INV-01, IDN-03,
// OPS-01 (counts started or submitted by ops are audited).

package com.microstock.inventory.application

import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.InventoryErrors
import com.microstock.inventory.api.StockAdjusted
import com.microstock.inventory.domain.CountedLine
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.domain.StockCountResult
import com.microstock.inventory.infrastructure.CountKind
import com.microstock.inventory.infrastructure.CountRow
import com.microstock.inventory.infrastructure.CountStatus
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.JdbcStockCounts
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * A count and what to count. [expectedUnits] is hidden (null) from the stockist while the count is open,
 * so the count is blind and honest; ops always see it.
 *
 * @property accuracyBps INV-08 score once submitted (10 000 = 100 %)
 */
data class StockCountView(
    val id: UUID,
    val stockistId: UUID,
    val kind: CountKind,
    val status: CountStatus,
    val createdAt: Instant,
    val submittedAt: Instant?,
    val linesTotal: Int,
    val linesMatching: Int?,
    val unitsOff: Int?,
    val accuracyBps: Int?,
    val lines: List<StockCountLineView>,
)

/** One batch to count. */
data class StockCountLineView(
    val batchId: UUID,
    val position: Int,
    val skuId: UUID,
    val skuName: String,
    val packSize: String,
    val barcode: String,
    val brandName: String,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val expectedUnits: Int?,
    val countedUnits: Int?,
)

/** One counted batch in a submission. */
data class CountedBatch(
    val batchId: UUID,
    val countedUnits: Int,
)

/** Count use cases. */
@Service
class StockCountService(
    private val counts: JdbcStockCounts,
    private val ledger: JdbcLedger,
    private val context: InventoryContext,
    private val lowStock: LowStockMonitor,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
    private val inbox: ExceptionsInbox,
) {
    /**
     * Starts a count of every batch the stockist holds, or returns the count already open. The stockist
     * starts their monthly count; ops start monthly or surprise counts (audited, OPS-01).
     */
    @Transactional
    fun start(
        caller: AuthenticatedUser,
        stockistId: StockistId,
        kind: CountKind,
        reason: String?,
    ): StockCountView {
        val stockist = context.stockistFor(caller, stockistId)
        context.requireRole(caller, Role.STOCKIST, message = "Only the stockist or ops can start a count.")
        if (kind == CountKind.SURPRISE && !caller.hasRole(Role.OPS)) throw ValidationException("Only ops can start a surprise count.")
        counts.openFor(stockistId)?.let { return view(caller, it) }
        val row =
            CountRow(UuidV7.next(), stockist.cityId, stockistId, kind, CountStatus.OPEN, caller.auditLabel(), null, context.now(), null)
        counts.insert(row, ledger.forStockist(stockistId).map { it.id })
        if (caller.hasRole(Role.OPS)) {
            if (reason.isNullOrBlank()) {
                throw ValidationException(
                    "Please give a reason for starting this count.",
                    mapOf("field" to "reason"),
                )
            }
            audit.record(
                AuditEntry(
                    AuditCategory.STOCK,
                    "stock-count.started",
                    "StockCount",
                    row.id.toString(),
                    caller.auditLabel(),
                    row.cityId,
                    reason,
                ),
            )
        }
        return view(caller, requireNotNull(counts.find(row.id)))
    }

    /** The stockist's open count, or null. */
    @Transactional(readOnly = true)
    fun open(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): StockCountView? {
        context.stockistFor(caller, stockistId)
        return counts.openFor(stockistId)?.let { view(caller, it) }
    }

    /** A stockist's counts, newest first. */
    @Transactional(readOnly = true)
    fun history(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): List<StockCountView> {
        context.stockistFor(caller, stockistId)
        return counts.forStockist(stockistId).map { view(caller, it, withLines = false) }
    }

    /** One count (its stockist, or ops). */
    @Transactional(readOnly = true)
    fun get(
        caller: AuthenticatedUser,
        id: UUID,
    ): StockCountView = view(caller, visible(caller, id))

    /**
     * INV-08: compares each counted batch with the ledger now; every difference becomes a
     * COUNT_ADJUSTMENT movement and a `StockAdjusted` event, and the count gets its accuracy score.
     *
     * @throws DomainException with COUNT_CLOSED if already submitted
     * @throws ValidationException if a batch is left out, unknown or negative
     */
    @Transactional
    fun submit(
        caller: AuthenticatedUser,
        id: UUID,
        counted: List<CountedBatch>,
        reason: String?,
    ): StockCountView {
        val count = visible(caller, id, forUpdate = true)
        context.requireRole(caller, Role.STOCKIST, message = "Only the stockist or ops can submit a count.")
        if (count.status != CountStatus.OPEN) throw DomainException(InventoryErrors.COUNT_CLOSED, "This count was already submitted.")
        val lines = counts.lines(id)
        val byBatch = counted.associate { it.batchId to it.countedUnits }
        if (byBatch.values.any { it < 0 }) throw ValidationException("A count can't be below zero.")
        lines.firstOrNull { it.batchId.value !in byBatch }?.let { throw ValidationException("Please count every item before you finish.") }
        if (byBatch.keys.any { b -> lines.none { it.batchId.value == b } }) throw ValidationException("An item is not part of this count.")
        val compared =
            lines.map { line ->
                val batch = requireNotNull(ledger.lock(line.batchId))
                val found = requireNotNull(byBatch[line.batchId.value])
                counts.recordLine(id, line.batchId, batch.onHand, found)
                batch to CountedLine(batch.onHand, found)
            }
        compared.filter { (_, c) -> c.difference != 0 }.forEach { (batch, c) -> adjust(caller, count, batch.id, c) }
        val result = StockCountResult.of(compared.map { it.second })
        counts.submit(id, result, caller.auditLabel())
        if (caller.hasRole(Role.OPS)) {
            audit.record(
                AuditEntry(
                    AuditCategory.STOCK,
                    "stock-count.submitted",
                    "StockCount",
                    id.toString(),
                    caller.auditLabel(),
                    count.cityId,
                    reason,
                    after = result,
                ),
            )
        }
        if (compared.any { (_, c) -> c.difference != 0 }) raiseMismatch(count, compared.map { it.second })
        compared.map { it.first.skuId }.distinct().forEach { lowStock.evaluate(it, count.stockistId) }
        return view(caller, requireNotNull(counts.find(id)))
    }

    // INV-08: the ledger is already corrected; ops review the difference in the exceptions inbox.
    private fun raiseMismatch(
        count: CountRow,
        lines: List<CountedLine>,
    ) {
        val stockist = context.stockist(count.stockistId)?.displayName ?: "the stockist"
        val units = lines.sumOf { kotlin.math.abs(it.difference) }
        inbox.raise(
            NewException(
                cityId = count.cityId,
                kind = ExceptionKind.STOCK_MISMATCH,
                module = INVENTORY_MODULE,
                referenceType = "StockCount",
                referenceId = count.id.toString(),
                orderId = null,
                title = "Count difference at $stockist",
                detail = "$units unit(s) differ from the ledger; the ledger was adjusted (INV-08).",
                dueAt = null,
                suggestedAction = "REVIEW",
                suggestedLabel = "Mark reviewed",
                data = mapOf("stockCountId" to count.id.toString(), "stockistId" to count.stockistId.toString()),
            ),
        )
    }

    // INV-08: the difference goes into the ledger; reporting counts it against the stockist's accuracy.
    private fun adjust(
        caller: AuthenticatedUser,
        count: CountRow,
        batchId: StockBatchId,
        line: CountedLine,
    ) {
        val batch = requireNotNull(ledger.find(batchId))
        val reason = "Stock count: counted ${line.counted}, ledger said ${line.expected}"
        ledger.append(
            NewMovement(
                batch,
                MovementType.COUNT_ADJUSTMENT,
                line.difference,
                0,
                reason,
                caller.auditLabel(),
                null,
                "StockCount",
                count.id,
            ),
        )
        outbox.append(
            INVENTORY_MODULE,
            StockAdjusted(
                batch.id,
                batch.skuId,
                batch.stockistId,
                MovementType.COUNT_ADJUSTMENT.name,
                line.difference,
                reason,
                count.id,
                batch.cityId,
            ),
        )
    }

    private fun visible(
        caller: AuthenticatedUser,
        id: UUID,
        forUpdate: Boolean = false,
    ): CountRow {
        val row = counts.find(id, forUpdate)
        if (row == null || !caller.canAccessStockist(row.stockistId)) throw NotFoundException("Stock count", id)
        return row
    }

    private fun view(
        caller: AuthenticatedUser,
        row: CountRow,
        withLines: Boolean = true,
    ): StockCountView {
        val lines = counts.lines(row.id)
        // Blind count: a stockist sees expected units only after submitting.
        val showExpected = caller.hasRole(Role.OPS) || row.status != CountStatus.OPEN
        val lineViews =
            if (!withLines) {
                emptyList()
            } else {
                lines.map { line ->
                    val batch = requireNotNull(ledger.find(line.batchId))
                    val sku = context.sku(batch.skuId)
                    StockCountLineView(
                        batch.id.value,
                        line.position,
                        sku.id.value,
                        sku.name,
                        sku.packSize,
                        sku.barcode,
                        context.brandName(sku.brandId),
                        batch.batchNumber,
                        batch.expiryDate,
                        if (showExpected) line.expectedUnits ?: batch.onHand else null,
                        line.countedUnits,
                    )
                }
            }
        val r = row.result
        return StockCountView(
            row.id,
            row.stockistId.value,
            row.kind,
            row.status,
            row.createdAt,
            row.submittedAt,
            lines.size,
            r?.linesMatching,
            r?.unitsOff,
            r?.accuracyBps,
            lineViews,
        )
    }
}
