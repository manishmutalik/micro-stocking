// Events the inventory module publishes (handover module 3: StockReceived, StockReserved,
// StockReleased, StockPicked, StockAdjusted, LowStock, BatchNearExpiry). Payloads are each class's
// properties as JSON.

package com.microstock.inventory.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.ReservationId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import java.time.LocalDate
import java.util.UUID

/** Name of this module in the outbox. */
const val INVENTORY_MODULE = "inventory"

/** A stockist received an inbound note. [hasIssues] when cartons were refused, missing, short or damaged. */
data class StockReceived(
    val inboundNoteId: UUID,
    val brandId: BrandId,
    val stockistId: StockistId,
    val unitsReceived: Int,
    val hasIssues: Boolean,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockReceived"
    override val aggregateType = "InboundNote"
    override val aggregateId get() = inboundNoteId.toString()
}

/** INV-04: stock was held for an order. */
data class StockReserved(
    val reservationId: ReservationId,
    val orderId: OrderId,
    val stockistId: StockistId,
    val units: Int,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockReserved"
    override val aggregateType = "Reservation"
    override val aggregateId get() = reservationId.toString()
}

/** A hold was released: order cancelled, checkout abandoned or hold expired (INV-05). */
data class StockReleased(
    val reservationId: ReservationId,
    val orderId: OrderId,
    val stockistId: StockistId,
    val reason: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockReleased"
    override val aggregateType = "Reservation"
    override val aggregateId get() = reservationId.toString()
}

/** The reserved units of an order were taken off the shelf. */
data class StockPicked(
    val reservationId: ReservationId,
    val orderId: OrderId,
    val stockistId: StockistId,
    val units: Int,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockPicked"
    override val aggregateType = "Reservation"
    override val aggregateId get() = reservationId.toString()
}

/**
 * Stock changed for a reason other than receiving or an order: a count difference (INV-08), a transfer
 * or a return to the brand. [countId] is set for count differences, which count against the stockist's
 * accuracy score.
 */
data class StockAdjusted(
    val batchId: StockBatchId,
    val skuId: SkuId,
    val stockistId: StockistId,
    val movementType: String,
    val quantity: Int,
    val reason: String,
    val countId: UUID?,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockAdjusted"
    override val aggregateType = "StockBatch"
    override val aggregateId get() = batchId.toString()
}

/** Sellable units of a SKU in an area dropped under `inventory.lowStockUnits`. */
data class LowStock(
    val skuId: SkuId,
    val brandId: BrandId,
    val areaId: AreaId,
    val sellableUnits: Int,
    val threshold: Int,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "LowStock"
    override val aggregateType = "Sku"
    override val aggregateId get() = skuId.toString()
}

/** INV-07: a batch has under `shelfLife.minDaysAtDispatch` left and can't be picked; the brand should pull it back. */
data class BatchNearExpiry(
    val batchId: StockBatchId,
    val skuId: SkuId,
    val brandId: BrandId,
    val stockistId: StockistId,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val units: Int,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "BatchNearExpiry"
    override val aggregateType = "StockBatch"
    override val aggregateId get() = batchId.toString()
}
