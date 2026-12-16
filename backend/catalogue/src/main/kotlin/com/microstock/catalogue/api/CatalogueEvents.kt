// Events the catalogue module publishes (handover module 2: BrandApproved, BrandPlanChanged,
// SkuCreated, SkuUpdated, SkuDeactivated). Payloads are each class's properties as JSON.

package com.microstock.catalogue.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import java.time.LocalDate

/** Name of this module in the outbox. */
const val CATALOGUE_MODULE = "catalogue"

/** Ops approved a brand's verification (CAT-02): its products may now appear on the Storefront. */
data class BrandApproved(
    val brandId: BrandId,
    val plan: BrandPlan,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "BrandApproved"
    override val aggregateType = "Brand"
    override val aggregateId get() = brandId.toString()
}

/** CAT-05: a brand's plan changes from [effectiveFrom] (the next billing month). Payments bills from then. */
data class BrandPlanChanged(
    val brandId: BrandId,
    val fromPlan: BrandPlan,
    val toPlan: BrandPlan,
    val effectiveFrom: LocalDate,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "BrandPlanChanged"
    override val aggregateType = "Brand"
    override val aggregateId get() = brandId.toString()
}

/** A brand added a SKU that passed CAT-01. */
data class SkuCreated(
    val skuId: SkuId,
    val brandId: BrandId,
    val name: String,
    val sellingPricePaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "SkuCreated"
    override val aggregateType = "Sku"
    override val aggregateId get() = skuId.toString()
}

/** A brand changed a SKU's details or price. */
data class SkuUpdated(
    val skuId: SkuId,
    val brandId: BrandId,
    val changedFields: List<String>,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "SkuUpdated"
    override val aggregateType = "Sku"
    override val aggregateId get() = skuId.toString()
}

/** A SKU was taken off sale. */
data class SkuDeactivated(
    val skuId: SkuId,
    val brandId: BrandId,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "SkuDeactivated"
    override val aggregateType = "Sku"
    override val aggregateId get() = skuId.toString()
}
