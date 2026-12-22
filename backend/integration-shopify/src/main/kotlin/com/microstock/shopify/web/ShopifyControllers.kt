// REST endpoints of the Shopify integration (module 9): the calls the Shopify app makes (install, webhooks,
// delivery rates, the settings screen inside Shopify) and the brand portal's `shopify` feature.
// Rules: SHP-01, SHP-05, BRP-01 / IDN-03 (a brand sees only its own connection), BRP-02.

package com.microstock.shopify.web

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.application.DeliveryOptionsInput
import com.microstock.shopify.application.DeliveryRates
import com.microstock.shopify.application.IncomingWebhook
import com.microstock.shopify.application.LinkCodeView
import com.microstock.shopify.application.LocationOptionView
import com.microstock.shopify.application.ProductSyncResult
import com.microstock.shopify.application.RatesResponse
import com.microstock.shopify.application.ShopConnections
import com.microstock.shopify.application.ShopifyConnectionView
import com.microstock.shopify.application.ShopifyErrors
import com.microstock.shopify.application.ShopifySettings
import com.microstock.shopify.application.ShopifyWebhooks
import com.microstock.shopify.application.VariantMappingView
import com.microstock.shopify.application.WebhookResult
import com.microstock.shopify.domain.WebhookSignature
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.ShopRow
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Body of `POST /shopify/app/installs`: what the app received from Shopify for a store. */
data class InstallBody(
    val shop: String,
    val accessToken: String,
    val scopes: String = "",
    val linkCode: String? = null,
    /** When the access token expires; null for an old non-expiring token. */
    val expiresAt: Instant? = null,
    val refreshToken: String? = null,
    val refreshTokenExpiresAt: Instant? = null,
)

/** Body of `POST .../link`: the brand's connection code. */
data class LinkBody(
    val code: String,
)

/** Body of `PUT .../variants/mapping`: match a variant to a product, or unmatch it with a null [skuId]. */
data class MappingBody(
    val variantGid: String,
    val skuId: UUID? = null,
)

/** Body of `PUT .../locations`. */
data class LocationBody(
    val cityId: UUID,
    val locationGid: String,
)

/** A store after an install or link. */
data class ShopStatusView(
    val shop: String,
    val status: String,
    val brandId: BrandId?,
)

/**
 * Calls from apps/shopify-app. None carries a user token: each carries the app secret shared with the app
 * (`X-Microstock-App-Secret`), and the settings-screen calls name the store the app verified from Shopify's
 * session token.
 */
@RestController
@RequestMapping("/api/v1/shopify/app")
class ShopifyAppController(
    private val connections: ShopConnections,
    private val webhooks: ShopifyWebhooks,
    private val rates: DeliveryRates,
    private val settings: ShopifySettings,
    private val properties: ShopifyProperties,
    private val objectMapper: ObjectMapper,
) {
    /** Flow 1: the app obtained a store's offline token (token exchange or OAuth). */
    @PostMapping("/installs")
    @ResponseStatus(HttpStatus.CREATED)
    fun install(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @RequestBody body: InstallBody,
    ): ShopStatusView {
        trust(secret)
        val shop =
            connections.recordInstall(
                body.shop,
                body.accessToken,
                body.scopes,
                body.linkCode?.ifBlank { null },
                body.expiresAt,
                body.refreshToken,
                body.refreshTokenExpiresAt,
            )
        return ShopStatusView(shop.shopDomain, shop.status.name, shop.brandId)
    }

    /** SHP-01: a Shopify webhook, forwarded with Shopify's headers and the exact body. */
    @PostMapping("/webhooks")
    fun webhook(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @RequestHeader("X-Shopify-Topic") topic: String,
        @RequestHeader("X-Shopify-Shop-Domain") shop: String,
        @RequestHeader("X-Shopify-Webhook-Id") webhookId: String,
        @RequestHeader("X-Shopify-Hmac-Sha256", required = false) signature: String?,
        @RequestBody body: ByteArray,
    ): WebhookResult {
        trust(secret)
        return webhooks.receive(IncomingWebhook(topic, shop, webhookId, signature, body))
    }

    /** Flow 6: Shopify's delivery-rate request, forwarded by the app (signed by Shopify like a webhook). */
    @PostMapping("/rates")
    fun rates(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @RequestHeader("X-Shopify-Shop-Domain") shop: String,
        @RequestHeader("X-Shopify-Hmac-Sha256", required = false) signature: String?,
        @RequestBody body: ByteArray,
    ): RatesResponse {
        trust(secret)
        if (!WebhookSignature.verify(body, signature, properties.apiSecret)) {
            throw DomainException(ShopifyErrors.UNTRUSTED, "The rate request signature doesn't match.")
        }
        return rates.rates(shop, objectMapper.readTree(body))
    }

    /** The settings screen inside Shopify: the store's connection. 404 if the store never installed the app. */
    @GetMapping("/shops/{shop}")
    fun shop(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
    ): ShopifyConnectionView = settings.forShop(store(secret, shop))

    /** The brand pasted its connection code in the settings screen. */
    @PostMapping("/shops/{shop}/link")
    fun link(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
        @RequestBody body: LinkBody,
    ): ShopifyConnectionView {
        trust(secret)
        return settings.forShop(connections.link(shop, body.code))
    }

    /** Variants and their matches. */
    @GetMapping("/shops/{shop}/variants")
    fun variants(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
    ): VariantMappingView = settings.variants(store(secret, shop))

    /** Matches or unmatches a variant. */
    @PutMapping("/shops/{shop}/variants/mapping")
    fun map(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
        @RequestBody body: MappingBody,
    ): VariantMappingView = settings.map(store(secret, shop), body.variantGid, body.skuId?.let(::SkuId))

    /** Reads the store's products again. */
    @PostMapping("/shops/{shop}/products/sync")
    fun syncProducts(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
    ): ProductSyncResult = settings.syncProducts(store(secret, shop))

    /** Changes the delivery options at checkout. */
    @PutMapping("/shops/{shop}/delivery-options")
    fun deliveryOptions(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
        @RequestBody body: DeliveryOptionsInput,
    ): ShopifyConnectionView = settings.setDeliveryOptions(store(secret, shop), body)

    /** The store's locations to choose from. */
    @GetMapping("/shops/{shop}/locations")
    fun locations(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
    ): List<LocationOptionView> = settings.locationOptions(store(secret, shop))

    /** Picks the location holding a city's stock. */
    @PutMapping("/shops/{shop}/locations")
    fun setLocation(
        @RequestHeader(APP_SECRET, required = false) secret: String?,
        @PathVariable shop: String,
        @RequestBody body: LocationBody,
    ): ShopifyConnectionView = settings.setLocation(store(secret, shop), CityId(body.cityId), body.locationGid)

    private fun store(
        secret: String?,
        shop: String,
    ): ShopRow {
        trust(secret)
        return connections.shopByDomain(shop)
    }

    // Only the Shopify app knows the shared secret; compared in constant time. No secret configured = no access.
    private fun trust(secret: String?) {
        val expected = properties.appSecret
        if (expected.isBlank() || secret == null || !MessageDigest.isEqual(expected.toByteArray(), secret.toByteArray())) {
            throw DomainException(ShopifyErrors.UNTRUSTED, "This endpoint is for the Micro Stockist Shopify app only.")
        }
    }

    private companion object {
        const val APP_SECRET = "X-Microstock-App-Secret"
    }
}

/** The brand portal's `shopify` feature (Fulfil plan only: BRP-02). */
@RestController
@RequestMapping("/api/v1/brands/{brandId}/shopify")
class BrandShopifyController(
    private val connections: ShopConnections,
    private val settings: ShopifySettings,
    private val shops: JdbcShops,
) {
    /** Connection status, install link, matching progress, recent orders and sync errors. */
    @GetMapping
    fun connection(
        @PathVariable brandId: UUID,
    ): ShopifyConnectionView = settings.forBrand(allowed(brandId))

    /** A connection code to paste in the app inside Shopify (or carry in the install link). */
    @PostMapping("/link-code")
    @ResponseStatus(HttpStatus.CREATED)
    fun linkCode(
        @PathVariable brandId: UUID,
    ): LinkCodeView {
        val caller = CurrentUser.require()
        return connections.newLinkCode(allowed(brandId, caller), caller.auditLabel())
    }

    /** The store's variants and the brand's products to match them to. */
    @GetMapping("/variants")
    fun variants(
        @PathVariable brandId: UUID,
    ): VariantMappingView = settings.variants(activeShop(brandId))

    /** Matches a variant to a product, or unmatches it. */
    @PutMapping("/variants/mapping")
    fun map(
        @PathVariable brandId: UUID,
        @RequestBody body: MappingBody,
    ): VariantMappingView = settings.map(activeShop(brandId), body.variantGid, body.skuId?.let(::SkuId))

    /** Reads the store's products again. */
    @PostMapping("/products/sync")
    fun syncProducts(
        @PathVariable brandId: UUID,
    ): ProductSyncResult = settings.syncProducts(activeShop(brandId))

    /** Changes the delivery options at the store's checkout. */
    @PutMapping("/delivery-options")
    fun deliveryOptions(
        @PathVariable brandId: UUID,
        @RequestBody body: DeliveryOptionsInput,
    ): ShopifyConnectionView {
        settings.setDeliveryOptions(activeShop(brandId), body)
        return settings.forBrand(BrandId(brandId))
    }

    /** Pushes stock to Shopify now. */
    @PostMapping("/stock/push")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun pushStock(
        @PathVariable brandId: UUID,
    ) = settings.pushStockNow(activeShop(brandId))

    // BRP-01 / IDN-03: only the brand's own users (and ops) see or change its connection.
    private fun allowed(
        brandId: UUID,
        caller: AuthenticatedUser = CurrentUser.require(),
    ): BrandId {
        val brand = BrandId(brandId)
        if (!caller.canAccessBrand(
                brand,
            )
        ) {
            throw DomainException(ErrorCode.FORBIDDEN, "You can only see your own brand's Shopify connection.")
        }
        return brand
    }

    private fun activeShop(brandId: UUID): ShopRow =
        shops.activeForBrand(allowed(brandId))
            ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Connect your Shopify store first.")
}
