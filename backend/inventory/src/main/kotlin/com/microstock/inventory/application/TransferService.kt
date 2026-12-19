// Ops moves stock between stockists or back to the brand, and brands ask for returns.
// Module: inventory (module 3). Rules: INV-01 (movements with who, why and a photo), INV-06 (only
// unreserved units move), IDN-02 (only to a verified stockist), IDN-03, OPS-01 (reason + audit log).

package com.microstock.inventory.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.StockAdjusted
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.infrastructure.BatchRow
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.JdbcReturnRequests
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.inventory.infrastructure.ReturnRow
import com.microstock.inventory.infrastructure.ReturnStatus
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

/**
 * A transfer: [units] of one batch to another stockist ([toStockistId]) or, when that is null, back to
 * the brand. [returnRequestId] closes the brand's request it carries out.
 */
data class TransferInput(
    val batchId: UUID,
    val units: Int,
    val toStockistId: UUID?,
    val reason: String,
    val photoKey: String?,
    val returnRequestId: UUID? = null,
)

/** The batches after a transfer. */
data class TransferView(
    val fromBatchId: UUID,
    val fromOnHand: Int,
    val toBatchId: UUID?,
    val toOnHand: Int?,
)

/** A brand's request to have stock sent back. [stockistId] / [batchId] null means "ops choose". */
data class ReturnRequestInput(
    val skuId: UUID,
    val units: Int,
    val reason: String,
    val stockistId: UUID? = null,
    val batchId: UUID? = null,
)

/** A return request as the brand and ops see it. */
data class ReturnRequestView(
    val id: UUID,
    val brandId: UUID,
    val skuId: UUID,
    val skuName: String,
    val stockistId: UUID?,
    val stockistName: String?,
    val batchId: UUID?,
    val units: Int,
    val reason: String,
    val status: ReturnStatus,
    val createdAt: Instant,
)

/** Transfers and return requests. */
@Service
class TransferService(
    private val ledger: JdbcLedger,
    private val returns: JdbcReturnRequests,
    private val catalogue: CatalogueApi,
    private val photos: PhotoService,
    private val context: InventoryContext,
    private val lowStock: LowStockMonitor,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
) {
    /**
     * Ops move unreserved units of a batch to another verified stockist (TRANSFER_OUT + TRANSFER_IN) or
     * back to the brand (RETURN). Needs a reason (OPS-01) and a photo of the goods (INV-01).
     *
     * @throws ValidationException if more units are asked for than are free, or the destination is wrong
     */
    @Transactional
    fun transfer(
        caller: AuthenticatedUser,
        input: TransferInput,
    ): TransferView {
        val photo = checkTransfer(caller, input)
        val from = ledger.lock(StockBatchId(input.batchId)) ?: throw NotFoundException("Batch", input.batchId)
        val free = (from.onHand - from.reserved).coerceAtLeast(0)
        if (input.units > free) reject("Only $free units of this batch are free to move.", "units")
        val request = input.returnRequestId?.let { returns.find(it) ?: throw NotFoundException("Return request", it) }
        val to = input.toStockistId?.let { destination(from, StockistId(it)) }
        if (request != null && (to != null || request.brandId != from.brandId)) {
            reject("A return request is carried out by sending stock back to its brand.", "returnRequestId")
        }
        if (to == null) {
            move(caller, from, MovementType.RETURN, -input.units, input.reason, photo)
        } else {
            move(caller, from, MovementType.TRANSFER_OUT, -input.units, input.reason, photo)
            move(caller, to, MovementType.TRANSFER_IN, input.units, input.reason, photo)
        }
        request?.let { returns.close(it.id, ReturnStatus.DONE) }
        audit.record(
            AuditEntry(
                AuditCategory.STOCK,
                if (to == null) "stock.returned-to-brand" else "stock.transferred",
                "StockBatch",
                from.id.toString(),
                caller.auditLabel(),
                from.cityId,
                input.reason,
                after = mapOf("units" to input.units, "toStockistId" to input.toStockistId),
            ),
        )
        lowStock.evaluate(from.skuId, from.stockistId)
        to?.let { lowStock.evaluate(it.skuId, it.stockistId) }
        return TransferView(
            from.id.value,
            requireNotNull(ledger.find(from.id)).onHand,
            to?.id?.value,
            to?.let {
                requireNotNull(ledger.find(it.id)).onHand
            },
        )
    }

    // OPS-01: ops only, with a reason; INV-01: with a photo of the goods.
    private fun checkTransfer(
        caller: AuthenticatedUser,
        input: TransferInput,
    ): String {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, "Only ops can move stock between homes.")
        if (input.reason.isBlank()) reject("Please give a reason for this transfer.", "reason")
        if (input.units <= 0) reject("Please enter how many units to move.", "units")
        return photos.requireAttachable(caller, input.photoKey, "the stock being moved")
    }

    private fun reject(
        message: String,
        field: String,
    ): Nothing = throw ValidationException(message, mapOf("field" to field))

    /** A brand asks for stock to come back (own brand only, IDN-03). */
    @Transactional
    fun requestReturn(
        caller: AuthenticatedUser,
        brandId: BrandId,
        input: ReturnRequestInput,
    ): ReturnRequestView {
        val brand = catalogue.brand(brandId)?.takeIf { caller.canAccessBrand(brandId) } ?: throw NotFoundException("Brand", brandId)
        context.requireRole(caller, Role.BRAND_USER, message = "Only the brand's team can ask for a return.")
        val sku = catalogue.sku(SkuId(input.skuId))?.takeIf { it.brandId == brandId } ?: throw NotFoundException("SKU", input.skuId)
        if (input.units <= 0) reject("Please enter how many units to return.", "units")
        if (input.reason.isBlank()) reject("Please say why you want the stock back.", "reason")
        val batch =
            input.batchId?.let {
                ledger.find(StockBatchId(it))?.takeIf { b -> b.brandId == brandId }
                    ?: throw NotFoundException("Batch", it)
            }
        val row =
            ReturnRow(
                UuidV7.next(),
                brand.cityId,
                brandId,
                sku.id,
                batch?.stockistId ?: input.stockistId?.let(::StockistId),
                batch?.id,
                input.units,
                input.reason.trim(),
                ReturnStatus.REQUESTED,
                caller.auditLabel(),
                context.now(),
            )
        returns.insert(row)
        return view(row)
    }

    /** A brand's return requests, or (for ops with no brand) every open one. */
    @Transactional(readOnly = true)
    fun returnRequests(
        caller: AuthenticatedUser,
        brandId: BrandId?,
    ): List<ReturnRequestView> {
        if (brandId == null &&
            !caller.hasRole(Role.OPS)
        ) {
            throw DomainException(ErrorCode.FORBIDDEN, "Only ops can see every return request.")
        }
        if (brandId != null && !caller.canAccessBrand(brandId)) throw NotFoundException("Brand", brandId)
        return returns.list(brandId).map(::view)
    }

    // IDN-02: stock only goes to a verified stockist in the same city; the batch keeps its number and expiry.
    private fun destination(
        from: BatchRow,
        stockistId: StockistId,
    ): BatchRow {
        val stockist = context.stockist(stockistId)?.takeIf { it.cityId == from.cityId } ?: throw NotFoundException("Stockist", stockistId)
        if (stockistId == from.stockistId) throw ValidationException("Choose a different stockist to move the stock to.")
        context.requireAssignable(stockist)
        return ledger.findOrCreate(from.cityId, from.brandId, from.skuId, stockistId, from.batchNumber, from.expiryDate)
    }

    private fun move(
        caller: AuthenticatedUser,
        batch: BatchRow,
        type: MovementType,
        units: Int,
        reason: String,
        photo: String,
    ) {
        ledger.append(NewMovement(batch, type, units, 0, reason, caller.auditLabel(), photo, "Transfer", null))
        outbox.append(
            INVENTORY_MODULE,
            StockAdjusted(batch.id, batch.skuId, batch.stockistId, type.name, units, reason, null, batch.cityId),
        )
    }

    private fun view(row: ReturnRow) =
        ReturnRequestView(
            row.id,
            row.brandId.value,
            row.skuId.value,
            catalogue.sku(row.skuId)?.name ?: "",
            row.stockistId?.value,
            row.stockistId?.let { context.stockist(it)?.displayName },
            row.batchId?.value,
            row.units,
            row.reason,
            row.status,
            row.createdAt,
        )
}
