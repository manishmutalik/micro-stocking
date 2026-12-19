// Public interface of the inventory module (module 3) for other modules: orders (reservations and
// availability), dispatch and the Shopify sync (availability), the pack screen (picking).
// Rules: INV-03, INV-04, INV-05, INV-06, INV-07.

package com.microstock.inventory.api

import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.ReservationId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import java.time.Instant
import java.time.LocalDate

/**
 * What other modules may ask the inventory.
 *
 * The handover lists `GET /availability` and `POST /reservations`, `/confirm`, `/release` as internal
 * endpoints for orders. In the modular monolith they are these in-process calls (ADR 0015); they can
 * become HTTP endpoints unchanged if orders ever moves to its own service.
 */
interface InventoryApi {
    /**
     * INV-06 / INV-07: units of [skuId] that can be sold in [areaId] now: on hand minus reserved, over
     * batches with at least `shelfLife.minDaysAtDispatch` left, at stockists that may hold stock (IDN-02).
     */
    fun availability(
        skuId: SkuId,
        areaId: AreaId,
    ): Int

    /** INV-06: sellable units of [skuId] at one stockist (the same pool serves both plans and every channel). */
    fun availabilityAtStockist(
        skuId: SkuId,
        stockistId: StockistId,
    ): Int

    /**
     * INV-04: holds stock for every line of an order at one stockist, before payment, so two customers
     * can't buy the last unit. Batches are chosen first-expiry-first-out (INV-03), skipping short-dated
     * ones (INV-07). The hold lasts `reservation.holdMinutes` (INV-05). Calling again for the same order
     * returns the existing reservation.
     *
     * @throws com.microstock.shared.api.errors.DomainException with [InventoryErrors.INSUFFICIENT_STOCK]
     *   if any line can't be fully reserved (nothing is reserved then)
     */
    fun reserve(request: ReservationRequest): ReservationSummary

    /**
     * Confirms a reservation once the order is paid; it then no longer expires.
     *
     * @throws com.microstock.shared.api.errors.DomainException with [InventoryErrors.RESERVATION_CLOSED]
     *   if it was already released or expired
     */
    fun confirm(id: ReservationId): ReservationSummary

    /** Releases a reservation (order cancelled or checkout abandoned). Releasing twice does nothing. */
    fun release(
        id: ReservationId,
        reason: String,
    ): ReservationSummary

    /** The reservation for [orderId], or null. */
    fun reservationForOrder(orderId: OrderId): ReservationSummary?

    /**
     * STK-03: checks a scanned unit against a reservation before it goes into the pack. Refuses a
     * different SKU, a batch out of first-expiry-first-out order (INV-03) and a unit with under
     * `shelfLife.minDaysAtDispatch` left (INV-07), each with a one-line reason.
     */
    fun checkPick(
        id: ReservationId,
        skuId: SkuId,
        batchNumber: String,
    ): PickCheck

    /**
     * Takes the reserved units off the shelf (PICK movements) once the stockist has packed the order.
     *
     * @throws com.microstock.shared.api.errors.DomainException with [InventoryErrors.SHORT_DATED] if a
     *   reserved batch has dropped under `shelfLife.minDaysAtDispatch` since it was reserved (INV-07)
     */
    fun pick(
        id: ReservationId,
        actor: String,
        photoKey: String,
    ): ReservationSummary
}

/** Error codes inventory callers may see. Codes never change once released. */
object InventoryErrors {
    /** INV-04: not enough sellable units at the stockist for at least one line; `details.lines` says which. */
    val INSUFFICIENT_STOCK = ErrorCode("INSUFFICIENT_STOCK", 409)

    /** The reservation was already released or expired (INV-05). */
    val RESERVATION_CLOSED = ErrorCode("RESERVATION_CLOSED", 409)

    /** INV-07: a unit has under `shelfLife.minDaysAtDispatch` left. */
    val SHORT_DATED = ErrorCode("SHORT_DATED", 409)

    /** IDN-02: the stockist may not be given stock (not approved, or suspended). */
    val STOCKIST_NOT_ASSIGNABLE = ErrorCode("STOCKIST_NOT_ASSIGNABLE", 409)

    /** The inbound note was already received or cancelled. */
    val NOTE_CLOSED = ErrorCode("NOTE_CLOSED", 409)

    /** The stock count was already submitted or cancelled. */
    val COUNT_CLOSED = ErrorCode("COUNT_CLOSED", 409)
}

/** A request to hold stock for one order at one stockist. */
data class ReservationRequest(
    val orderId: OrderId,
    val stockistId: StockistId,
    val lines: List<ReservationLineRequest>,
)

/** One SKU and quantity to hold. */
data class ReservationLineRequest(
    val skuId: SkuId,
    val quantity: Int,
)

/** Life cycle of a reservation. */
enum class ReservationStatus { ACTIVE, CONFIRMED, RELEASED, EXPIRED, PICKED }

/** A reservation as other modules see it. */
data class ReservationSummary(
    val id: ReservationId,
    val orderId: OrderId,
    val stockistId: StockistId,
    val status: ReservationStatus,
    val expiresAt: Instant,
    val lines: List<ReservedBatch>,
)

/** Units held from one batch, in the order they should be picked (INV-03). */
data class ReservedBatch(
    val skuId: SkuId,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val quantity: Int,
)

/**
 * The verdict on one scanned unit (STK-03).
 *
 * @property reason one plain line for the stockist when not [ok]
 */
data class PickCheck(
    val ok: Boolean,
    val problem: PickProblem?,
    val reason: String?,
)

/** Why a scanned unit can't go into the pack. */
enum class PickProblem { NOT_IN_ORDER, WRONG_BATCH, SHORT_DATED }
