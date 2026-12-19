// Stock count endpoints for the stockist app's guided count and for ops. Module: inventory (module 3).
// Rules: INV-08, STK-01 (submit is safe to retry with an Idempotency-Key), IDN-03.

package com.microstock.inventory.web

import com.microstock.inventory.application.CountedBatch
import com.microstock.inventory.application.StockCountService
import com.microstock.inventory.application.StockCountView
import com.microstock.inventory.infrastructure.CountKind
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.idempotency.IdempotencyService
import com.microstock.shared.api.ids.StockistId
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Body of `POST /stock-counts`. Ops give a [reason] (OPS-01). */
data class StartCountBody(
    val stockistId: UUID,
    val kind: CountKind = CountKind.MONTHLY,
    val reason: String? = null,
)

/** Body of `POST /stock-counts/{id}/submit`: every line of the count. */
data class SubmitCountBody(
    val lines: List<CountedBatch>,
    val reason: String? = null,
)

/** Stock counts. */
@RestController
@RequestMapping("/api/v1")
class StockCountController(
    private val counts: StockCountService,
    private val idempotent: Idempotent,
) {
    /** Starts a count of everything the stockist holds, or returns the one already open. */
    @PostMapping("/stock-counts")
    fun start(
        @RequestBody body: StartCountBody,
    ): StockCountView = counts.start(CurrentUser.require(), StockistId(body.stockistId), body.kind, body.reason)

    /** The stockist's open count; 204 when there is none. */
    @GetMapping("/stockists/{stockistId}/stock-counts/open")
    fun open(
        @PathVariable stockistId: UUID,
    ): ResponseEntity<StockCountView> =
        counts.open(CurrentUser.require(), StockistId(stockistId))?.let { ResponseEntity.ok(it) } ?: ResponseEntity.noContent().build()

    /** A stockist's counts, newest first, without lines. */
    @GetMapping("/stockists/{stockistId}/stock-counts")
    fun history(
        @PathVariable stockistId: UUID,
    ): List<StockCountView> = counts.history(CurrentUser.require(), StockistId(stockistId))

    /** One count with its lines (expected units hidden from the stockist until submitted). */
    @GetMapping("/stock-counts/{id}")
    fun get(
        @PathVariable id: UUID,
    ): StockCountView = counts.get(CurrentUser.require(), id)

    /**
     * INV-08: submits the count; differences become adjustment movements. Send an `Idempotency-Key`.
     *
     * @throws com.microstock.shared.api.errors.DomainException COUNT_CLOSED if already submitted
     */
    @PostMapping("/stock-counts/{id}/submit")
    fun submit(
        @PathVariable id: UUID,
        @RequestBody body: SubmitCountBody,
        @RequestHeader(IdempotencyService.HEADER, required = false) key: String?,
    ): StockCountView {
        val caller = CurrentUser.require()
        return idempotent.run("inventory.count-submit", key, StockCountView::class.java, caller.stockistId ?: caller.userId, id, body) {
            counts.submit(caller, id, body.lines, body.reason)
        }
    }
}
