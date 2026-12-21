// Planning stock to send to stockists and receiving it. Module: inventory (module 3).
// Rules: INV-01 (inbound movements with who, why and a shelf photo), INV-02 (short shelf life refused at
// receiving), IDN-02 (only verified stockists get stock), IDN-03 (own brand / own stockist only),
// BRP-04 (plain-language rejections).

package com.microstock.inventory.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuStatus
import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.InventoryErrors
import com.microstock.inventory.api.StockReceived
import com.microstock.inventory.domain.InboundPlanning
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.domain.ShelfLife
import com.microstock.inventory.infrastructure.CartonRow
import com.microstock.inventory.infrastructure.CartonStatus
import com.microstock.inventory.infrastructure.JdbcInboundNotes
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.inventory.infrastructure.NoteRow
import com.microstock.inventory.infrastructure.NoteStatus
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Inbound notes: plan, list, cancel, receive. */
@Service
class InboundService(
    private val notes: JdbcInboundNotes,
    private val ledger: JdbcLedger,
    private val catalogue: CatalogueApi,
    private val areas: AreaLocator,
    private val photos: PhotoService,
    private val context: InventoryContext,
    private val lowStock: LowStockMonitor,
    private val outbox: EventOutbox,
    private val inbox: ExceptionsInbox,
) {
    /**
     * Plans stock for one stockist and creates a labelled carton for every [PlanLine.unitsPerCarton] units.
     *
     * @throws DomainException with STOCKIST_NOT_ASSIGNABLE (IDN-02)
     * @throws ValidationException for another brand's or inactive SKU, bad quantities, or stock that
     *   would be refused at receiving today (INV-02, checked early so the brand doesn't ship it)
     */
    @Transactional
    fun plan(
        caller: AuthenticatedUser,
        input: PlanInboundInput,
    ): InboundNoteView {
        val brandId = BrandId(input.brandId)
        val brand = catalogue.brand(brandId)?.takeIf { caller.canAccessBrand(brandId) } ?: throw NotFoundException("Brand", brandId)
        context.requireRole(caller, Role.BRAND_USER, message = "Only the brand's team or ops can plan stock.")
        val stockist = context.stockist(StockistId(input.stockistId))?.takeIf { it.cityId == brand.cityId }
        stockist ?: throw ValidationException("Please choose a stockist in your city.", mapOf("field" to "stockistId"))
        context.requireAssignable(stockist)
        if (input.lines.isEmpty()) throw ValidationException("Add at least one product to send.")
        val today = context.today(brand.cityId)
        val minExpiry = ShelfLife.minExpiryAtInbound(today, context.minMonthsAtInbound(brand.cityId))
        val noteId = UuidV7.next()
        var position = 0
        val cartons =
            input.lines.flatMap { line ->
                validateLine(line, brandId, minExpiry)
                InboundPlanning.cartons(line.units, line.unitsPerCarton).map { units ->
                    CartonRow(
                        UuidV7.next(),
                        noteId,
                        SkuId(line.skuId),
                        InboundPlanning.newLabelCode(),
                        position++,
                        units,
                        line.batchNumber.trim(),
                        line.expiryDate,
                        CartonStatus.EXPECTED,
                    )
                }
            }
        if (cartons.size > MAX_CARTONS) throw ValidationException("One delivery can have at most $MAX_CARTONS cartons. Please split it.")
        val note = NoteRow(noteId, brand.cityId, brandId, stockist.id, NoteStatus.EXPECTED, caller.auditLabel(), null, null, context.now())
        notes.insert(note, cartons)
        return view(note)
    }

    /**
     * Suggests how to split [units] of one SKU across the city's verified stockists: whole cartons,
     * evenly, extra cartons to whoever holds the least of it now.
     */
    @Transactional(readOnly = true)
    fun suggestSplit(
        caller: AuthenticatedUser,
        brandId: BrandId,
        skuId: SkuId,
        units: Int,
        unitsPerCarton: Int,
    ): List<SplitSuggestion> {
        val brand = catalogue.brand(brandId)?.takeIf { caller.canAccessBrand(brandId) } ?: throw NotFoundException("Brand", brandId)
        val sku = context.sku(skuId).takeIf { it.brandId == brandId } ?: throw NotFoundException("SKU", skuId)
        if (units <= 0 || unitsPerCarton <= 0) throw ValidationException("Units and carton size must be more than zero.")
        val stockists = context.assignableStockists(brand.cityId)
        val held = ledger.forSku(sku.id).groupBy { it.stockistId }.mapValues { (_, b) -> b.sumOf { it.onHand } }
        val split = InboundPlanning.suggestSplit(units, unitsPerCarton, stockists.map { it.id to (held[it.id] ?: 0) })
        return stockists.map {
            SplitSuggestion(it.id.value, it.displayName, it.areaId.value, areas.area(it.areaId)?.name, held[it.id] ?: 0, split[it.id] ?: 0)
        }
    }

    /** IDN-03: a brand's notes, newest first. */
    @Transactional(readOnly = true)
    fun listForBrand(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): List<InboundNoteView> {
        if (!caller.canAccessBrand(brandId)) throw NotFoundException("Brand", brandId)
        return views(notes.forBrand(brandId))
    }

    /** IDN-03: a stockist's notes still to receive, oldest first. */
    @Transactional(readOnly = true)
    fun openForStockist(
        caller: AuthenticatedUser,
        stockistId: StockistId,
    ): List<InboundNoteView> {
        context.stockistFor(caller, stockistId)
        return views(notes.forStockist(stockistId, listOf(NoteStatus.EXPECTED)))
    }

    /** One note: its brand, its stockist, or ops (IDN-03). */
    @Transactional(readOnly = true)
    fun get(
        caller: AuthenticatedUser,
        id: UUID,
    ): InboundNoteView = view(visible(caller, id))

    /** Cancels a note that hasn't been received (brand or ops). */
    @Transactional
    fun cancel(
        caller: AuthenticatedUser,
        id: UUID,
    ): InboundNoteView {
        val note = visible(caller, id)
        context.requireRole(caller, Role.BRAND_USER, message = "Only the brand's team or ops can cancel a delivery.")
        if (note.status != NoteStatus.EXPECTED) throw DomainException(InventoryErrors.NOTE_CLOSED, "This delivery was already received.")
        notes.cancel(id)
        return view(requireNotNull(notes.find(id)))
    }

    /**
     * Records a delivery: each scanned carton with its batch, expiry and units, plus a photo of the stock
     * on the shelf. Good units go into the ledger as INBOUND movements (INV-01). Cartons with under
     * `shelfLife.minMonthsAtReceiving` left are refused (INV-02); damaged units are handed back; cartons not
     * scanned are missing. Any of these marks the note `RECEIVED_WITH_ISSUES` for the brand and ops.
     *
     * @throws DomainException with NOTE_CLOSED if the note was already received or cancelled
     * @throws ValidationException for an unknown label, impossible quantities or a missing photo
     */
    @Transactional
    fun receive(
        caller: AuthenticatedUser,
        id: UUID,
        input: ReceiveInput,
    ): InboundNoteView {
        val note = visible(caller, id, forUpdate = true)
        context.requireRole(caller, Role.STOCKIST, message = "Only the stockist or ops can receive stock.")
        if (note.status != NoteStatus.EXPECTED) {
            throw DomainException(InventoryErrors.NOTE_CLOSED, "This delivery was already received or cancelled.")
        }
        val photoKey = photos.requireAttachable(caller, input.photoKey, "the stock on the shelf")
        val cartons = notes.cartons(listOf(id)).associateBy { it.labelCode }
        val receipts = input.cartons.associateBy { it.labelCode.trim().uppercase() }
        receipts.keys.firstOrNull { it !in cartons }?.let { throw ValidationException("Carton $it is not on this delivery.") }
        val today = context.today(note.cityId)
        val minMonths = context.minMonthsAtInbound(note.cityId)
        val recorded =
            cartons.values.map { carton ->
                recordCarton(caller, note, carton, receipts[carton.labelCode], today, minMonths, photoKey)
            }
        val hasIssues = recorded.any { it.issue != null }
        notes.markReceived(id, if (hasIssues) NoteStatus.RECEIVED_WITH_ISSUES else NoteStatus.RECEIVED, photoKey, caller.auditLabel())
        val units = recorded.filter { it.status == CartonStatus.RECEIVED }.sumOf { goodUnits(it) }
        outbox.append(INVENTORY_MODULE, StockReceived(id, note.brandId, note.stockistId, units, hasIssues, note.cityId))
        if (hasIssues) raiseMismatch(note, recorded.count { it.issue != null })
        recorded.map { it.skuId }.distinct().forEach { lowStock.evaluate(it, note.stockistId) }
        return view(requireNotNull(notes.find(id)))
    }

    // Ops exceptions inbox: a delivery with refused, missing, short or damaged cartons needs a look.
    private fun raiseMismatch(
        note: NoteRow,
        cartonsWithIssues: Int,
    ) {
        val stockist = context.stockist(note.stockistId)?.displayName ?: "the stockist"
        inbox.raise(
            NewException(
                cityId = note.cityId,
                kind = ExceptionKind.STOCK_MISMATCH,
                module = INVENTORY_MODULE,
                referenceType = "InboundNote",
                referenceId = note.id.toString(),
                orderId = null,
                title = "Delivery to $stockist arrived with issues",
                detail = "$cartonsWithIssues carton(s) from ${context.brandName(note.brandId)} were refused, missing, short or damaged.",
                dueAt = null,
                suggestedAction = "REVIEW",
                suggestedLabel = "Mark reviewed",
                data = mapOf("inboundNoteId" to note.id.toString(), "stockistId" to note.stockistId.toString()),
            ),
        )
    }

    // INV-01 / INV-02: one carton's outcome, and its INBOUND movement when stock is accepted.
    @Suppress("LongParameterList")
    private fun recordCarton(
        caller: AuthenticatedUser,
        note: NoteRow,
        carton: CartonRow,
        receipt: CartonReceipt?,
        today: java.time.LocalDate,
        minMonths: Int,
        photoKey: String,
    ): CartonRow {
        if (receipt == null) return carton.copy(status = CartonStatus.MISSING, issue = "Carton not received.").also(notes::recordCarton)
        if (receipt.receivedUnits < 0 || receipt.damagedUnits < 0 || receipt.damagedUnits > receipt.receivedUnits) {
            throw ValidationException("Carton ${carton.labelCode}: damaged units can't be more than the units received.")
        }
        val batch = receipt.batchNumber?.trim()?.takeIf { it.isNotEmpty() } ?: carton.batchNumber
        val expiry = receipt.expiryDate ?: carton.expiryDate
        val base =
            carton.copy(
                receivedUnits = receipt.receivedUnits,
                damagedUnits = receipt.damagedUnits,
                receivedBatch = batch,
                receivedExpiry = expiry,
            )
        // INV-02: short shelf life is refused at the door; nothing enters the ledger.
        if (ShelfLife.refusedAtInbound(expiry, today, minMonths)) {
            val issue = "Refused: expires ${DATE.format(expiry)}, under $minMonths months of shelf life left."
            return base.copy(status = CartonStatus.REFUSED, issue = issue).also(notes::recordCarton)
        }
        val recorded = base.copy(status = CartonStatus.RECEIVED, issue = receiptIssue(carton, receipt, batch, expiry))
        notes.recordCarton(recorded)
        val good = goodUnits(recorded)
        if (good > 0) {
            val row = ledger.findOrCreate(note.cityId, note.brandId, carton.skuId, note.stockistId, batch, expiry)
            ledger.append(
                NewMovement(
                    row,
                    MovementType.INBOUND,
                    good,
                    reason = "Received carton ${carton.labelCode}",
                    actor = caller.auditLabel(),
                    photoKey = photoKey,
                    referenceType = "InboundNote",
                    referenceId = note.id,
                ),
            )
        }
        return recorded
    }

    private fun receiptIssue(
        carton: CartonRow,
        receipt: CartonReceipt,
        batch: String,
        expiry: java.time.LocalDate,
    ): String? {
        val issues =
            buildList {
                if (receipt.receivedUnits != carton.expectedUnits) add("${receipt.receivedUnits} of ${carton.expectedUnits} units")
                if (receipt.damagedUnits > 0) add("${receipt.damagedUnits} damaged")
                if (batch != carton.batchNumber) add("batch $batch, label said ${carton.batchNumber}")
                if (expiry != carton.expiryDate) add("expiry ${DATE.format(expiry)}, label said ${DATE.format(carton.expiryDate)}")
            }
        return issues.takeIf { it.isNotEmpty() }?.joinToString("; ")?.replaceFirstChar { it.uppercase() }
    }

    private fun goodUnits(c: CartonRow) = (c.receivedUnits ?: 0) - (c.damagedUnits ?: 0)

    private fun validateLine(
        line: PlanLine,
        brandId: BrandId,
        minExpiry: java.time.LocalDate,
    ) {
        val sku =
            catalogue.sku(SkuId(line.skuId))?.takeIf { it.brandId == brandId }
                ?: reject("One of the products isn't in your catalogue.", "skuId")
        when {
            sku.status != SkuStatus.ACTIVE -> reject("${sku.name} is not active, so it can't be sent.", "skuId")
            line.units <= 0 || line.unitsPerCarton <= 0 -> reject("${sku.name}: units and carton size must be more than zero.", "units")
            line.batchNumber.isBlank() -> reject("${sku.name}: please enter the batch number.", "batchNumber")
            // INV-02, early: the stockist would have to refuse it at the door.
            line.expiryDate.isBefore(minExpiry) ->
                reject(
                    "${sku.name}: shelf life must last until ${DATE.format(minExpiry)} when it arrives, or the stockist will refuse it.",
                    "expiryDate",
                )
        }
    }

    private fun reject(
        message: String,
        field: String,
    ): Nothing = throw ValidationException(message, mapOf("field" to field))

    // IDN-03: the note's brand, its stockist, or ops; everyone else gets 404.
    private fun visible(
        caller: AuthenticatedUser,
        id: UUID,
        forUpdate: Boolean = false,
    ): NoteRow {
        val note = notes.find(id, forUpdate)
        if (note == null || !(caller.canAccessBrand(note.brandId) || caller.canAccessStockist(note.stockistId))) {
            throw NotFoundException("Inbound note", id)
        }
        return note
    }

    private fun view(note: NoteRow) = views(listOf(note)).single()

    private fun views(rows: List<NoteRow>): List<InboundNoteView> {
        val cartons = notes.cartons(rows.map { it.id }).groupBy { it.noteId }
        val skus =
            cartons.values
                .flatten()
                .map { it.skuId }
                .distinct()
                .associateWith { catalogue.sku(it) }
        return rows.map { n ->
            val stockist = context.stockist(n.stockistId)
            InboundNoteView(
                n.id,
                n.brandId.value,
                catalogue.brand(n.brandId)?.displayName ?: "",
                n.stockistId.value,
                stockist?.displayName ?: "",
                stockist?.let { areas.area(it.areaId)?.name },
                n.status,
                n.createdAt,
                n.receivedAt,
                ShelfLife.minExpiryAtInbound(context.today(n.cityId), context.minMonthsAtInbound(n.cityId)),
                cartons[n.id].orEmpty().sumOf { it.expectedUnits },
                cartons[n.id].orEmpty().map { cartonView(it, skus[it.skuId]) },
            )
        }
    }

    private fun cartonView(
        c: CartonRow,
        sku: com.microstock.catalogue.api.SkuSummary?,
    ) = CartonView(
        c.id,
        c.labelCode,
        c.position,
        c.skuId.value,
        sku?.name ?: "",
        sku?.packSize ?: "",
        sku?.barcode ?: "",
        c.expectedUnits,
        c.batchNumber,
        c.expiryDate,
        c.status,
        c.receivedUnits,
        c.damagedUnits,
        c.receivedBatch,
        c.receivedExpiry,
        c.issue,
    )

    private companion object {
        /** Technical limit on one note's size, so a typo can't create thousands of labels. Not a business rule. */
        const val MAX_CARTONS = 200
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    }
}
