// Public interface of the dispatch module (module 5) for other modules: orders (choosing stockists at
// checkout, reschedules, progress) and delivery (trip details, booking and delivery status).
// Rules: DSP-01, DSP-02, DSP-04, DSP-06.

package com.microstock.dispatch.api

import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.TripId
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** What other modules may ask dispatch. */
interface DispatchApi {
    /**
     * DSP-01 / DSP-02: chooses the stockist (or, when nobody holds every line, the fewest stockists)
     * to pack a new order, and records the choice as provisional until the order is paid. Orders then
     * holds the stock of each part at its stockist (INV-04). Planning the same order again returns the
     * existing plan.
     *
     * @throws com.microstock.shared.api.errors.DomainException with [DispatchErrors.NO_STOCKIST] when no
     *   combination of available stockists in the area can fill the order
     */
    fun planOrder(request: OrderPlanRequest): OrderPlan

    /**
     * The customer moved the order to another day (tracking page). Dispatch moves its assignments to
     * the new slot, keeping the stockist when they are available that day and reassigning otherwise
     * (DSP-03).
     */
    fun orderRescheduled(
        orderId: OrderId,
        slotDate: LocalDate,
        windowStart: LocalTime,
        windowEnd: LocalTime,
    )

    /** How far an order's parts have got, or null when dispatch has never seen the order. */
    fun progress(orderId: OrderId): DispatchProgress?

    /**
     * The live parts of an order (one per stockist), with each part's pack deadline. Notifications uses
     * it for the stockist's pick request (NTF, `StockistAssigned`).
     */
    fun partsForOrder(orderId: OrderId): List<OrderPartView>

    /**
     * What a stockist packed between [from] (inclusive) and [until] (exclusive), for their monthly pay
     * (PAY-05): packed order parts, and on-time packing over the parts whose deadline fell in that time.
     */
    fun packingRecord(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
    ): PackingRecord

    /** The trips (not cancelled) carrying parts of an order. */
    fun tripsForOrder(orderId: OrderId): List<TripId>

    /** A trip with its pickup and drops, for the delivery module, or null. */
    fun trip(id: TripId): TripDetails?

    /**
     * DSP-06: trips per carrier code in [cityId] over the 7 days before [now] (planned, booked or done;
     * cancelled trips don't count).
     */
    fun carrierTripsLast7Days(
        cityId: CityId,
        now: Instant,
    ): Map<String, Int>

    /**
     * Delivery booked the trip (by API or by hand, DLV-05), possibly with another carrier than planned
     * when the first one failed (DLV-01).
     */
    fun tripBooked(
        id: TripId,
        carrierCode: String,
        pricePaise: Long?,
    )

    /**
     * Delivery reports a trip's progress: `PICKED_UP` for the whole trip, `DELIVERED` or `FAILED` for
     * the drops holding [orderIds] (all drops when null).
     */
    fun tripStatusChanged(
        id: TripId,
        status: String,
        orderIds: Collection<OrderId>?,
    )
}

/**
 * Implemented by the delivery module: which carriers can serve a trip, at what price (DLV-01), and
 * whether they take several drops in one booking (DSP-04). Dispatch defines it so delivery can depend on
 * dispatch, never the other way round.
 */
interface CarrierQuotes {
    /** The enabled carriers of [cityId] that can serve a pickup with [drops] drops, cheapest first when quoted. */
    fun options(
        cityId: CityId,
        pickup: GeoPoint,
        drops: List<GeoPoint>,
    ): List<CarrierOptionView>
}

/**
 * One carrier's offer for a trip.
 *
 * @property quotePaise price from the carrier's API, or null for a carrier booked by hand (DLV-05)
 */
data class CarrierOptionView(
    val code: String,
    val name: String,
    val supportsMultiDrop: Boolean,
    val quotePaise: Long?,
)

/** Error codes dispatch callers may see. Codes never change once released. */
object DispatchErrors {
    /** DSP-02: no available stockist (or combination of up to three) in the area can fill the order. */
    val NO_STOCKIST = ErrorCode("NO_STOCKIST", 409)

    /** The assignment is no longer the stockist's to pack (moved, cancelled or packed). */
    val ASSIGNMENT_CLOSED = ErrorCode("ASSIGNMENT_CLOSED", 409)

    /** DSP-07: the area can't open yet; `details.reasons` says why. */
    val AREA_NOT_READY = ErrorCode("AREA_NOT_READY", 409)

    /** The trip is not in a state that allows this (for example handing over before it is booked). */
    val TRIP_STATE = ErrorCode("TRIP_STATE", 409)
}

/**
 * Everything dispatch needs to place an order: where it goes, when, and what to pack. Customer names
 * and phone numbers are not included: stockists never see them (ORD-06).
 *
 * @property orderCode short code printed on the pack and shown to riders, e.g. `#4F2A9C`
 * @property dropKey identifies the address; orders with the same key in the same slot become one drop (DSP-05)
 * @property dropLabel building and area for trip plans, without the flat number
 * @property instructions packing instructions shown on the pick list
 */
data class OrderPlanRequest(
    val orderId: OrderId,
    val cityId: CityId,
    val brandId: BrandId,
    val brandName: String,
    val channel: String,
    val orderCode: String,
    val orderValuePaise: Long,
    val areaId: AreaId,
    val location: GeoPoint,
    val dropKey: String,
    val dropLabel: String,
    val expressDelivery: Boolean,
    val slotDate: LocalDate,
    val windowStart: LocalTime,
    val windowEnd: LocalTime,
    val instructions: String?,
    val lines: List<OrderPlanLine>,
)

/** One line to pack. */
data class OrderPlanLine(
    val skuId: SkuId,
    val name: String,
    val packSize: String,
    val quantity: Int,
)

/**
 * A stockist's packing over a period.
 *
 * @property packed order parts packed in the period
 * @property due parts whose pack deadline passed in the period (including ones moved away after a miss)
 * @property onTime how many of [due] were packed by their deadline
 */
data class PackingRecord(
    val packed: Int,
    val due: Int,
    val onTime: Int,
) {
    /** On-time packing in basis points, or null when nothing was due. */
    val onTimeBps: Int? get() = if (due == 0) null else (onTime * 10_000L / due).toInt()
}

/** Who packs what (one part per stockist). */
data class OrderPlan(
    val parts: List<OrderPlanPart>,
)

/** One stockist's part of an order. */
data class OrderPlanPart(
    val stockistId: StockistId,
    val lines: Map<SkuId, Int>,
)

/**
 * An order's dispatch progress over all its parts.
 *
 * @property parts live parts (one per stockist)
 */
data class DispatchProgress(
    val parts: Int,
    val assigned: Int,
    val packed: Int,
    val pickedUp: Int,
    val delivered: Int,
    val failed: Int,
)

/**
 * One live part of an order.
 *
 * @property status `PROVISIONAL`, `ASSIGNED`, `PACKED` or `FAILED`
 * @property units how many units the stockist picks for this part
 * @property packDeadline when the part must be packed (DSP-04: the slot's planning time)
 */
data class OrderPartView(
    val stockistId: StockistId,
    val status: String,
    val units: Int,
    val packDeadline: Instant,
    val slotStartsAt: Instant,
)

/** A trip as the delivery module sees it. */
data class TripDetails(
    val id: TripId,
    val cityId: CityId,
    val tripCode: String,
    val stockistId: StockistId,
    val pickup: GeoPoint,
    val carrierCode: String?,
    val status: String,
    val slotStartsAt: Instant,
    val drops: List<TripDropDetails>,
)

/**
 * One drop of a trip.
 *
 * @property orderValuePaise value of the orders in it, for DLV-02's OTP rule
 */
data class TripDropDetails(
    val sequence: Int,
    val label: String,
    val location: GeoPoint,
    val orderIds: List<OrderId>,
    val orderValuePaise: Long,
    val status: String,
)
