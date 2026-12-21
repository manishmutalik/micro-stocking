// What makes the integration write to Shopify: stock changes (flow 4) and an imported order being picked
// up, delivered or failing (flow 5). Module: integration-shopify (module 9). Rules: SHP-04, SHP-05.

package com.microstock.shopify.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.orders.api.OrdersApi
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LinkStatus
import com.microstock.shopify.infrastructure.ShopStatus
import com.microstock.shopify.infrastructure.TaskKind
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Instant

/**
 * Flow 4: any stock movement of a brand with a connected store queues one push of that city's stock
 * (debounced by `shopify.stockSyncDelayMinutes`).
 */
@Component
class StockChangeTrigger(
    private val shops: JdbcShops,
    private val queue: SyncQueue,
    private val catalogue: CatalogueApi,
    private val orders: OrdersApi,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "shopify.stock-out"
    override val eventTypes = setOf("StockReceived", "StockReserved", "StockReleased", "StockPicked", "StockAdjusted")

    override fun handle(event: PublishedEvent) {
        val cityId = event.cityId ?: return
        val json = objectMapper.readTree(event.payloadJson)
        val brandId =
            json["brandId"]?.asString()?.let(BrandId::parse)
                ?: json["skuId"]?.asString()?.let { catalogue.sku(SkuId.parse(it))?.brandId }
                ?: json["orderId"]?.asString()?.let { orders.orderFacts(OrderId.parse(it))?.brandId }
                ?: return
        val shop = shops.activeForBrand(brandId) ?: return
        queue.stockChanged(shop, cityId)
    }
}

/** Flow 5: tracking goes back onto the Shopify order, so the brand's own emails go out. */
@Component
class TrackingTrigger(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val queue: SyncQueue,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) : EventHandler {
    override val consumerName = "shopify.tracking-out"
    override val eventTypes = setOf("OrderStatusChanged")

    override fun handle(event: PublishedEvent) {
        val json = objectMapper.readTree(event.payloadJson)
        val kind =
            when (json["to"]?.asString()) {
                "PICKED_UP" -> TaskKind.FULFIL
                "DELIVERED" -> TaskKind.MARK_DELIVERED
                "FAILED_DELIVERY" -> TaskKind.MARK_FAILED
                else -> return
            }
        val orderId = json["orderId"]?.asString()?.let(OrderId::parse) ?: return
        val link = sync.linkForOrder(orderId)?.takeIf { it.status == LinkStatus.IMPORTED } ?: return
        val shop = shops.find(link.shopId)?.takeIf { it.status == ShopStatus.ACTIVE } ?: return
        queue.enqueue(shop, kind, "track:${link.id}:$kind", mapOf("linkId" to link.id.toString()), Instant.now(clock))
    }
}
