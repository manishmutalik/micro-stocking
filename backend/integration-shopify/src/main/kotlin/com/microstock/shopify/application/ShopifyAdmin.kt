// The only door to Shopify's Admin API. Module: integration-shopify (module 9).
// HttpShopifyAdmin talks GraphQL to the real store; FakeShopifyAdmin stands in for tests and the demo.

package com.microstock.shopify.application

/** A store and the offline access token the app received for it. */
data class ShopAccess(
    val shopDomain: String,
    val accessToken: String,
)

/** A product variant as Shopify lists it (flow 2). */
data class RemoteVariant(
    val variantGid: String,
    val productTitle: String,
    val variantTitle: String?,
    val sku: String?,
    val barcode: String?,
    val inventoryItemGid: String?,
    val pricePaise: Long?,
)

/** A Shopify location (flow 4: one holds the network's stock for each city). */
data class RemoteLocation(
    val locationGid: String,
    val name: String,
    val active: Boolean,
)

/** One stock figure to set: [quantity] available units of an inventory item at a location. */
data class StockLevel(
    val inventoryItemGid: String,
    val locationGid: String,
    val quantity: Int,
)

/** Tracking written onto a Shopify fulfilment (flow 5), so the brand's own emails go out. */
data class TrackingInfo(
    val company: String,
    val number: String,
    val url: String,
)

/** A renewed access token; Shopify also hands back a new refresh token, and the old one stops working. */
data class RenewedToken(
    val accessToken: String,
    val expiresInSeconds: Long,
    val refreshToken: String,
    val refreshExpiresInSeconds: Long?,
)

/** A failed call to Shopify; [retryable] is false when trying again can't help (e.g. the app was removed). */
class ShopifyCallFailed(
    message: String,
    val retryable: Boolean = true,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** Calls to a store's Admin API. Every method may throw [ShopifyCallFailed]. */
interface ShopifyAdmin {
    /** Swaps [refreshToken] for a new access token (expiring offline tokens, ADR 0018). */
    fun renewToken(
        shopDomain: String,
        refreshToken: String,
    ): RenewedToken

    /** The store's display name. */
    fun shopName(access: ShopAccess): String

    /** Every product variant of the store. */
    fun variants(access: ShopAccess): List<RemoteVariant>

    /** The store's locations. */
    fun locations(access: ShopAccess): List<RemoteLocation>

    /** Creates a location named [name] in [city] that fulfils online orders; returns it. */
    fun addLocation(
        access: ShopAccess,
        name: String,
        city: String,
    ): RemoteLocation

    /**
     * Sets available stock (SHP-04: already minus the buffer), stocking each item at its location first
     * if needed. [idempotencyKey] makes a retried call harmless.
     */
    fun setStock(
        access: ShopAccess,
        levels: List<StockLevel>,
        idempotencyKey: String,
    )

    /**
     * Marks the whole Shopify order [orderId] (numeric ID) fulfilled with [tracking] and lets Shopify tell
     * the customer; returns the fulfilment's ID. Returns the existing fulfilment if it was already done.
     */
    fun fulfil(
        access: ShopAccess,
        orderId: String,
        tracking: TrackingInfo,
    ): String

    /** Adds a delivery event to a fulfilment: `DELIVERED`, `OUT_FOR_DELIVERY` or `FAILURE`. */
    fun fulfilmentEvent(
        access: ShopAccess,
        fulfilmentGid: String,
        status: String,
    )

    /**
     * Makes sure the store sends these webhook topics (Shopify's enum names, e.g. `ORDERS_CREATE`) to
     * [uri], adding only the missing ones. Shop-level subscriptions, so the app can be set up from
     * Shopify's Dev Dashboard without deploying an app configuration file.
     */
    fun ensureWebhooks(
        access: ShopAccess,
        uri: String,
        topics: List<String>,
    ): List<String>

    /** Registers the app's delivery-rate callback (flow 6) and returns the carrier service's ID. */
    fun registerCarrierService(
        access: ShopAccess,
        name: String,
        callbackUrl: String,
    ): String
}
