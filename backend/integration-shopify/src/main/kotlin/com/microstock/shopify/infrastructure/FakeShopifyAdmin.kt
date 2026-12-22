// An in-process stand-in for Shopify's Admin API, used until the app is connected to a real development
// store (`microstock.shopify.admin=fake`, the default) and by tests. Module: integration-shopify (module 9).

package com.microstock.shopify.infrastructure

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.shopify.application.RemoteLocation
import com.microstock.shopify.application.RemoteVariant
import com.microstock.shopify.application.RenewedToken
import com.microstock.shopify.application.ShopAccess
import com.microstock.shopify.application.ShopifyAdmin
import com.microstock.shopify.application.ShopifyCallFailed
import com.microstock.shopify.application.StockLevel
import com.microstock.shopify.application.TrackingInfo
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** A call the fake received, for tests and the demo log. */
data class FakeShopifyCall(
    val shopDomain: String,
    val operation: String,
    val detail: Map<String, Any?>,
)

/**
 * Pretends to be every installed store. Until a test sets a store's variants, a store lists the linked
 * brand's own products (same barcodes, so they map themselves) plus one gift-wrap variant that maps to
 * nothing, which is what a real store usually looks like.
 */
@Component
@ConditionalOnProperty(name = ["microstock.shopify.admin"], havingValue = "fake", matchIfMissing = true)
class FakeShopifyAdmin(
    private val shops: JdbcShops,
    private val catalogue: CatalogueApi,
) : ShopifyAdmin {
    private val log = LoggerFactory.getLogger(javaClass)
    private val variantsByShop = ConcurrentHashMap<String, List<RemoteVariant>>()
    private val locationsByShop = ConcurrentHashMap<String, MutableList<RemoteLocation>>()
    private val fulfilments = ConcurrentHashMap<String, String>()
    private val ids = AtomicInteger(FIRST_ID)
    private val failures = AtomicInteger(0)

    /** Every call received, oldest first. */
    val calls: MutableList<FakeShopifyCall> = CopyOnWriteArrayList()

    /** Makes the next [count] calls fail with a retryable error. */
    fun failNext(count: Int) = failures.set(count)

    /** Sets what [shopDomain] lists as its variants. */
    fun setVariants(
        shopDomain: String,
        variants: List<RemoteVariant>,
    ) {
        variantsByShop[shopDomain] = variants
    }

    /** Forgets every call and failure (tests). */
    fun reset() {
        calls.clear()
        failures.set(0)
    }

    override fun renewToken(
        shopDomain: String,
        refreshToken: String,
    ): RenewedToken {
        val n = ids.getAndIncrement()
        call(ShopAccess(shopDomain, refreshToken), "renewToken")
        return RenewedToken("fake-access-$n", HOUR_SECONDS, "fake-refresh-$n", NINETY_DAYS_SECONDS)
    }

    override fun shopName(access: ShopAccess): String {
        call(access, "shop")
        return access.shopDomain
            .removeSuffix(".myshopify.com")
            .split('-')
            .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    }

    override fun variants(access: ShopAccess): List<RemoteVariant> {
        call(access, "productVariants")
        return variantsByShop[access.shopDomain] ?: defaultVariants(access.shopDomain)
    }

    override fun locations(access: ShopAccess): List<RemoteLocation> {
        call(access, "locations")
        return locationsByShop.computeIfAbsent(access.shopDomain) {
            mutableListOf(RemoteLocation("gid://shopify/Location/${ids.incrementAndGet()}", "Shop location", true))
        }
    }

    override fun addLocation(
        access: ShopAccess,
        name: String,
        city: String,
    ): RemoteLocation {
        call(access, "locationAdd", mapOf("name" to name, "city" to city))
        val location = RemoteLocation("gid://shopify/Location/${ids.incrementAndGet()}", name, true)
        locations(access)
        locationsByShop.getValue(access.shopDomain).add(location)
        return location
    }

    override fun setStock(
        access: ShopAccess,
        levels: List<StockLevel>,
        idempotencyKey: String,
    ) {
        call(access, "inventorySetQuantities", mapOf("levels" to levels, "idempotencyKey" to idempotencyKey))
    }

    override fun fulfil(
        access: ShopAccess,
        orderId: String,
        tracking: TrackingInfo,
    ): String {
        call(access, "fulfillmentCreate", mapOf("orderId" to orderId, "tracking" to tracking))
        return fulfilments.computeIfAbsent("${access.shopDomain}/$orderId") { "gid://shopify/Fulfillment/${ids.incrementAndGet()}" }
    }

    override fun fulfilmentEvent(
        access: ShopAccess,
        fulfilmentGid: String,
        status: String,
    ) {
        call(access, "fulfillmentEventCreate", mapOf("fulfillmentId" to fulfilmentGid, "status" to status))
    }

    override fun ensureWebhooks(
        access: ShopAccess,
        uri: String,
        topics: List<String>,
    ): List<String> {
        call(access, "webhookSubscriptionCreate", mapOf("uri" to uri, "topics" to topics))
        return topics
    }

    override fun registerCarrierService(
        access: ShopAccess,
        name: String,
        callbackUrl: String,
    ): String {
        call(access, "carrierServiceCreate", mapOf("name" to name, "callbackUrl" to callbackUrl))
        return "gid://shopify/DeliveryCarrierService/${ids.incrementAndGet()}"
    }

    private fun call(
        access: ShopAccess,
        operation: String,
        detail: Map<String, Any?> = emptyMap(),
    ) {
        if (failures.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
            calls += FakeShopifyCall(access.shopDomain, "$operation (failed)", detail)
            throw ShopifyCallFailed("Shopify is unavailable (fake failure)")
        }
        calls += FakeShopifyCall(access.shopDomain, operation, detail)
        log.info("Fake Shopify {} for {}: {}", operation, access.shopDomain, detail.keys)
    }

    private fun defaultVariants(shopDomain: String): List<RemoteVariant> {
        val brandId = shops.findByDomain(shopDomain)?.brandId ?: return emptyList()
        val own =
            catalogue.skusOfBrand(brandId).mapIndexed { index, sku ->
                RemoteVariant(
                    variantGid = "gid://shopify/ProductVariant/${VARIANT_BASE + index}",
                    productTitle = sku.name,
                    variantTitle = sku.packSize,
                    sku = null,
                    barcode = sku.barcode,
                    inventoryItemGid = "gid://shopify/InventoryItem/${VARIANT_BASE + index}",
                    pricePaise = sku.sellingPrice.paise,
                )
            }
        val giftWrap =
            RemoteVariant(
                "gid://shopify/ProductVariant/$GIFT_WRAP_ID",
                "Gift wrap",
                null,
                "GIFT-WRAP",
                null,
                "gid://shopify/InventoryItem/$GIFT_WRAP_ID",
                GIFT_WRAP_PAISE,
            )
        return own + giftWrap
    }

    private companion object {
        const val FIRST_ID = 9000
        const val VARIANT_BASE = 44_000_000_001L
        const val GIFT_WRAP_ID = 44_000_000_999L
        const val GIFT_WRAP_PAISE = 4_900L
        const val HOUR_SECONDS = 3_600L
        const val NINETY_DAYS_SECONDS = 7_776_000L
    }
}
