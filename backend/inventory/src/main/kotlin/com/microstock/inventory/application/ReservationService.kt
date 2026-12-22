// Checkout holds, availability and picking: the inventory module's public API for orders, dispatch and
// the pack screen. Module: inventory (module 3).
// Rules: INV-03 (first-expiry-first-out), INV-04 (reserve before payment, row locks), INV-05 (holds
// expire), INV-06 (one pool, available = on hand - reserved), INV-07 (short-dated never picked), IDN-02.

package com.microstock.inventory.application

import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.InventoryErrors
import com.microstock.inventory.api.PickCheck
import com.microstock.inventory.api.PickProblem
import com.microstock.inventory.api.ReservationLineRequest
import com.microstock.inventory.api.ReservationRequest
import com.microstock.inventory.api.ReservationStatus
import com.microstock.inventory.api.ReservationSummary
import com.microstock.inventory.api.ReservedBatch
import com.microstock.inventory.api.StockPicked
import com.microstock.inventory.api.StockReleased
import com.microstock.inventory.api.StockReserved
import com.microstock.inventory.api.StorageHeld
import com.microstock.inventory.domain.Allocation
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.domain.PickRules
import com.microstock.inventory.domain.ReservedLine
import com.microstock.inventory.domain.ShelfLife
import com.microstock.inventory.domain.StorageDays
import com.microstock.inventory.infrastructure.BatchRow
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.JdbcReservations
import com.microstock.inventory.infrastructure.JdbcStockCounts
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.inventory.infrastructure.PhotoStorage
import com.microstock.inventory.infrastructure.ReservationLineRow
import com.microstock.inventory.infrastructure.ReservationRow
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.ReservationId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Implements [InventoryApi]. */
@Service
class ReservationService(
    private val ledger: JdbcLedger,
    private val reservations: JdbcReservations,
    private val levels: StockLevels,
    private val lowStock: LowStockMonitor,
    private val context: InventoryContext,
    private val settings: SettingsService,
    private val outbox: EventOutbox,
    private val photos: PhotoStorage,
    private val counts: JdbcStockCounts,
) : InventoryApi {
    @Transactional(readOnly = true)
    override fun availability(
        skuId: SkuId,
        areaId: AreaId,
    ): Int = levels.inArea(skuId, areaId)

    @Transactional(readOnly = true)
    override fun availabilityInCity(
        skuId: SkuId,
        cityId: CityId,
    ): Int = levels.inCity(skuId, cityId)

    @Transactional(readOnly = true)
    override fun availabilityAtStockist(
        skuId: SkuId,
        stockistId: StockistId,
    ): Int = levels.atStockist(skuId, stockistId)

    @Transactional
    override fun reserve(request: ReservationRequest): ReservationSummary {
        // Idempotent per order and stockist: a retried checkout gets the same hold back.
        reservations.openForOrderAt(request.orderId, request.stockistId)?.let { return summary(it) }
        if (request.lines.isEmpty() ||
            request.lines.any { it.quantity <= 0 }
        ) {
            throw ValidationException("Every line needs a quantity above zero.")
        }
        val stockist = context.stockist(request.stockistId) ?: throw NotFoundException("Stockist", request.stockistId)
        context.requireAssignable(stockist) // IDN-02
        val wanted = request.lines.groupBy { it.skuId }.mapValues { (_, l) -> l.sumOf { it.quantity } }
        val takes = allocate(stockist.id, stockist.cityId, wanted)
        val hold = Duration.ofMinutes(settings.number(SettingKey.RESERVATION_HOLD_MINUTES, stockist.cityId).toLong()) // INV-05
        val row =
            ReservationRow(
                ReservationId.new(),
                stockist.cityId,
                request.orderId,
                stockist.id,
                ReservationStatus.ACTIVE,
                context.now().plus(hold),
            )
        reservations.insert(row, takes.map { (batch, qty) -> ReservationLineRow(row.id, batch.id, batch.skuId, qty) })
        takes.forEach { (batch, qty) -> move(batch, MovementType.RESERVE, 0, qty, "Held for order ${request.orderId}", row) }
        outbox.append(INVENTORY_MODULE, StockReserved(row.id, row.orderId, row.stockistId, takes.sumOf { it.second }, row.cityId))
        wanted.keys.forEach { lowStock.evaluate(it, stockist.id) }
        return summary(row)
    }

    @Transactional
    override fun confirm(id: ReservationId): ReservationSummary {
        val row = reservations.find(id, forUpdate = true) ?: throw NotFoundException("Reservation", id)
        when (row.status) {
            ReservationStatus.ACTIVE -> reservations.updateStatus(id, ReservationStatus.CONFIRMED)
            ReservationStatus.CONFIRMED, ReservationStatus.PICKED -> Unit
            ReservationStatus.RELEASED, ReservationStatus.EXPIRED ->
                throw DomainException(InventoryErrors.RESERVATION_CLOSED, "This stock hold has ended. Please reserve again.")
        }
        return summary(requireNotNull(reservations.find(id)))
    }

    @Transactional
    override fun release(
        id: ReservationId,
        reason: String,
    ): ReservationSummary = close(id, ReservationStatus.RELEASED, reason)

    /** INV-05: releases a hold whose time ran out (called by [ReservationExpiryJob]). */
    @Transactional
    fun expire(id: ReservationId): ReservationSummary = close(id, ReservationStatus.EXPIRED, "Hold expired before payment")

    @Transactional(readOnly = true)
    override fun reservationsForOrder(orderId: OrderId): List<ReservationSummary> = reservations.forOrder(orderId).map(::summary)

    @Transactional
    override fun moveReservation(
        id: ReservationId,
        toStockistId: StockistId,
        reason: String,
    ): ReservationSummary {
        val row = reservations.find(id, forUpdate = true) ?: throw NotFoundException("Reservation", id)
        if (row.stockistId == toStockistId) return summary(row)
        if (row.status !in setOf(ReservationStatus.ACTIVE, ReservationStatus.CONFIRMED)) {
            throw DomainException(InventoryErrors.RESERVATION_CLOSED, "Only stock that is still on the shelf can move to another stockist.")
        }
        if (reservations.openForOrderAt(row.orderId, toStockistId) != null) {
            throw DomainException(ErrorCode.CONFLICT, "That stockist already packs another part of this order.")
        }
        val wanted = reservations.lines(id).groupBy { it.skuId }.mapValues { (_, l) -> l.sumOf { it.quantity } }
        // Reserve at the new stockist first: if they can't hold every line, nothing changes (INV-04).
        val moved = reserve(ReservationRequest(row.orderId, toStockistId, wanted.map { (sku, qty) -> ReservationLineRequest(sku, qty) }))
        // A paid order's hold stays confirmed at its new stockist.
        if (row.status == ReservationStatus.CONFIRMED) confirm(moved.id)
        close(id, ReservationStatus.RELEASED, reason)
        return summary(requireNotNull(reservations.find(moved.id)))
    }

    @Transactional(readOnly = true)
    override fun latestCountAccuracyBps(stockistId: StockistId): Int? = counts.latestAccuracyBps(stockistId)

    @Transactional(readOnly = true)
    override fun countAccuracyBps(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
    ): Int? = counts.accuracyBps(stockistId, from, until)

    @Transactional(readOnly = true)
    override fun storageHeld(
        cityId: CityId,
        from: LocalDate,
        until: LocalDate,
    ): List<StorageHeld> {
        val days = ChronoUnit.DAYS.between(from, until).toInt()
        return ledger
            .dailyChanges(cityId, context.zone(cityId), from, until)
            .groupBy { it.batchId }
            .values
            .map { changes ->
                val (units, unitDays) = StorageDays.held(changes.associate { it.dayIndex to it.units }, days)
                StorageHeld(changes.first().brandId, changes.first().stockistId, units, unitDays)
            }.groupBy { it.brandId to it.stockistId }
            .map { (key, held) -> StorageHeld(key.first, key.second, held.sumOf { it.unitsAtEnd }, held.sumOf { it.unitDays }) }
            .filter { it.unitDays > 0 }
    }

    @Transactional(readOnly = true)
    override fun photoAttachable(
        stockistId: StockistId?,
        key: String,
    ): Boolean = photos.get(key) != null && (stockistId == null || key.startsWith("stockists/$stockistId/"))

    @Transactional(readOnly = true)
    override fun checkPick(
        id: ReservationId,
        skuId: SkuId,
        batchNumber: String,
    ): PickCheck {
        val row = reservations.find(id) ?: throw NotFoundException("Reservation", id)
        val reserved = reservations.lines(id).map { line -> requireNotNull(ledger.find(line.batchId)) }
        val scanned = ledger.forSku(skuId, row.stockistId).firstOrNull { it.batchNumber == batchNumber.trim() }
        val verdict =
            PickRules.check(
                reserved.map { ReservedLine(it.skuId.value, it.batchNumber, it.expiryDate) },
                skuId.value,
                batchNumber.trim(),
                scanned?.expiryDate,
                context.today(row.cityId),
                context.minDaysAtDispatch(row.cityId),
            )
        return PickCheck(verdict.problem == null, verdict.problem?.let { PickProblem.valueOf(it.name) }, verdict.reason)
    }

    @Transactional
    override fun pick(
        id: ReservationId,
        actor: String,
        photoKey: String,
    ): ReservationSummary {
        val row = reservations.find(id, forUpdate = true) ?: throw NotFoundException("Reservation", id)
        if (row.status == ReservationStatus.PICKED) return summary(row)
        if (row.status != ReservationStatus.CONFIRMED) {
            throw DomainException(InventoryErrors.RESERVATION_CLOSED, "Only a paid order's stock can be picked.")
        }
        val today = context.today(row.cityId)
        val minDays = context.minDaysAtDispatch(row.cityId)
        val lines = reservations.lines(id).map { requireNotNull(ledger.lock(it.batchId)) to it.quantity }
        // INV-07: a batch can drop under the minimum between reservation and packing; never send it.
        lines.firstOrNull { (batch, _) -> !ShelfLife.sellable(batch.expiryDate, today, minDays) }?.let { (batch, _) ->
            throw DomainException(
                InventoryErrors.SHORT_DATED,
                "Batch ${batch.batchNumber} expires too soon to send.",
                mapOf("batchId" to batch.id.toString()),
            )
        }
        lines.forEach { (batch, qty) ->
            move(batch, MovementType.PICK, -qty, -qty, "Picked for order ${row.orderId}", row, actor, photoKey)
        }
        reservations.updateStatus(id, ReservationStatus.PICKED)
        outbox.append(INVENTORY_MODULE, StockPicked(id, row.orderId, row.stockistId, lines.sumOf { it.second }, row.cityId))
        return summary(requireNotNull(reservations.find(id)))
    }

    // INV-04: locks this stockist's batches of these SKUs (a concurrent checkout waits here, then sees our
    // hold) and picks batches earliest-expiry-first, skipping short-dated ones (INV-03, INV-07).
    private fun allocate(
        stockistId: StockistId,
        cityId: com.microstock.shared.api.ids.CityId,
        wanted: Map<SkuId, Int>,
    ): List<Pair<BatchRow, Int>> {
        val today = context.today(cityId)
        val minDays = context.minDaysAtDispatch(cityId)
        val batches = ledger.lockForStockist(stockistId, wanted.keys).groupBy { it.skuId }
        val byId = batches.values.flatten().associateBy { it.id.value }
        val short = mutableListOf<Map<String, Any>>()
        val takes =
            wanted.flatMap { (sku, quantity) ->
                val stock = batches[sku].orEmpty().map { it.stock() }
                val chosen = Allocation.firstExpiryFirstOut(stock, quantity, today, minDays)
                if (chosen == null) {
                    short +=
                        mapOf(
                            "skuId" to sku.toString(),
                            "requested" to quantity,
                            "available" to Allocation.sellableUnits(stock, today, minDays),
                        )
                }
                chosen.orEmpty().map { requireNotNull(byId[it.batchId]) to it.quantity }
            }
        if (short.isNotEmpty()) {
            throw DomainException(InventoryErrors.INSUFFICIENT_STOCK, "Sorry, not enough stock for this order.", mapOf("lines" to short))
        }
        return takes
    }

    // Ends an active or confirmed hold and gives its units back to the pool (RELEASE movements).
    private fun close(
        id: ReservationId,
        status: ReservationStatus,
        reason: String,
    ): ReservationSummary {
        val row = reservations.find(id, forUpdate = true) ?: throw NotFoundException("Reservation", id)
        if (row.status !in setOf(ReservationStatus.ACTIVE, ReservationStatus.CONFIRMED)) return summary(row)
        val lines = reservations.lines(id)
        lines.forEach { line -> move(requireNotNull(ledger.lock(line.batchId)), MovementType.RELEASE, 0, -line.quantity, reason, row) }
        reservations.updateStatus(id, status)
        outbox.append(INVENTORY_MODULE, StockReleased(id, row.orderId, row.stockistId, reason, row.cityId))
        lines.map { it.skuId }.distinct().forEach { lowStock.evaluate(it, row.stockistId) }
        return summary(requireNotNull(reservations.find(id)))
    }

    @Suppress("LongParameterList")
    private fun move(
        batch: BatchRow,
        type: MovementType,
        onHand: Int,
        reserved: Int,
        reason: String,
        row: ReservationRow,
        actor: String = "system:inventory",
        photoKey: String? = null,
    ) {
        ledger.append(NewMovement(batch, type, onHand, reserved, reason, actor, photoKey, "Reservation", row.id.value))
    }

    private fun summary(row: ReservationRow): ReservationSummary {
        val lines =
            reservations.lines(row.id).map { line ->
                val batch = requireNotNull(ledger.find(line.batchId))
                ReservedBatch(batch.skuId, batch.batchNumber, batch.expiryDate, line.quantity)
            }
        return ReservationSummary(row.id, row.orderId, row.stockistId, row.status, row.expiresAt, lines.sortedBy { it.expiryDate })
    }
}
