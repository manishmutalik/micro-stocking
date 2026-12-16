// Events the identity module publishes (handover module 1: StockistApproved, StockistSuspended,
// StockistReactivated, BrandUserAdded). Payloads are the properties of each class, as JSON.

package com.microstock.identity.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId

/** Name of this module in the outbox. */
const val IDENTITY_MODULE = "identity"

/** A stockist passed all five checks and may now be assigned stock and orders (IDN-02). */
data class StockistApproved(
    val stockistId: StockistId,
    val areaId: AreaId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockistApproved"
    override val aggregateType = "Stockist"
    override val aggregateId get() = stockistId.toString()
}

/** A stockist was suspended: dispatch stops assigning orders, inventory plans transfers. */
data class StockistSuspended(
    val stockistId: StockistId,
    val reason: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockistSuspended"
    override val aggregateType = "Stockist"
    override val aggregateId get() = stockistId.toString()
}

/** A suspended stockist was reactivated. */
data class StockistReactivated(
    val stockistId: StockistId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StockistReactivated"
    override val aggregateType = "Stockist"
    override val aggregateId get() = stockistId.toString()
}

/** Someone joined a brand's team (the brand's first admin at sign-up, or an invited teammate). */
data class BrandUserAdded(
    val brandId: BrandId,
    val brandUserId: java.util.UUID,
    val userId: UserId?,
    val brandRole: String,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "BrandUserAdded"
    override val aggregateType = "Brand"
    override val aggregateId get() = brandId.toString()
}
