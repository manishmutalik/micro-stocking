// Inbound note endpoints: brands plan stock, stockists receive it. Module: inventory (module 3).
// Rules: INV-01, INV-02, IDN-02, IDN-03, STK-01 (receive is safe to retry with an Idempotency-Key).

package com.microstock.inventory.web

import com.microstock.inventory.application.InboundNoteView
import com.microstock.inventory.application.InboundService
import com.microstock.inventory.application.PlanInboundInput
import com.microstock.inventory.application.ReceiveInput
import com.microstock.inventory.application.SplitSuggestion
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.idempotency.IdempotencyService
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Inbound notes. */
@RestController
@RequestMapping("/api/v1")
class InboundNoteController(
    private val inbound: InboundService,
    private val idempotent: Idempotent,
) {
    /**
     * Plans stock for one stockist; returns the note with one QR label code per carton.
     *
     * @throws com.microstock.shared.api.errors.DomainException STOCKIST_NOT_ASSIGNABLE (IDN-02), or 422
     *   VALIDATION_FAILED with a plain reason (for example short shelf life, INV-02)
     */
    @PostMapping("/inbound-notes")
    @ResponseStatus(HttpStatus.CREATED)
    fun plan(
        @RequestBody body: PlanInboundInput,
    ): InboundNoteView = inbound.plan(CurrentUser.require(), body)

    /** Suggests how many units of one SKU to send to each verified stockist in the brand's city. */
    @GetMapping("/brands/{brandId}/inbound-split")
    fun suggestSplit(
        @PathVariable brandId: UUID,
        @RequestParam skuId: UUID,
        @RequestParam units: Int,
        @RequestParam unitsPerCarton: Int,
    ): List<SplitSuggestion> = inbound.suggestSplit(CurrentUser.require(), BrandId(brandId), SkuId(skuId), units, unitsPerCarton)

    /** A brand's inbound notes, newest first (own brand, or ops). */
    @GetMapping("/brands/{brandId}/inbound-notes")
    fun listForBrand(
        @PathVariable brandId: UUID,
    ): List<InboundNoteView> = inbound.listForBrand(CurrentUser.require(), BrandId(brandId))

    /** A stockist's deliveries still to receive (the stockist, or ops). */
    @GetMapping("/stockists/{stockistId}/inbound-notes")
    fun openForStockist(
        @PathVariable stockistId: UUID,
    ): List<InboundNoteView> = inbound.openForStockist(CurrentUser.require(), StockistId(stockistId))

    /** One inbound note with its cartons. */
    @GetMapping("/inbound-notes/{id}")
    fun get(
        @PathVariable id: UUID,
    ): InboundNoteView = inbound.get(CurrentUser.require(), id)

    /** Cancels a note that hasn't been received. */
    @PostMapping("/inbound-notes/{id}/cancel")
    fun cancel(
        @PathVariable id: UUID,
    ): InboundNoteView = inbound.cancel(CurrentUser.require(), id)

    /**
     * Records the delivery: scanned cartons with batch, expiry, units and damage, plus the shelf photo
     * key from `POST /stock-photos`. Send an `Idempotency-Key` so retries after a dropped network are safe.
     *
     * @throws com.microstock.shared.api.errors.DomainException NOTE_CLOSED if already received
     */
    @PostMapping("/inbound-notes/{id}/receive")
    fun receive(
        @PathVariable id: UUID,
        @RequestBody body: ReceiveInput,
        @RequestHeader(IdempotencyService.HEADER, required = false) key: String?,
    ): InboundNoteView {
        val caller = CurrentUser.require()
        return idempotent.run("inventory.receive", key, InboundNoteView::class.java, caller.stockistId ?: caller.userId, id, body) {
            inbound.receive(caller, id, body)
        }
    }
}
