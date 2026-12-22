// Flow 1 (install): a store installs the app, then a brand's connection code ties it to a verified Fulfil
// brand. SHP-05: uninstalling stops every sync at once. Module: integration-shopify (module 9).
// Rules: SHP-02 (one brand per shop), SHP-05, CAT-02 (verified brands only).

package com.microstock.shopify.application

import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.BrandSummary
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shopify.domain.LinkCode
import com.microstock.shopify.domain.ShopDomain
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import com.microstock.shopify.infrastructure.StoredToken
import com.microstock.shopify.infrastructure.TaskKind
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Error codes of the Shopify integration. Codes never change once released. */
object ShopifyErrors {
    /** The connection code is unknown, used or expired. */
    val LINK_CODE_INVALID = ErrorCode("SHOPIFY_LINK_CODE_INVALID", 400)

    /** The brand can't connect a Shopify store (not verified, or on the Storefront plan: BRP-02). */
    val BRAND_NOT_ELIGIBLE = ErrorCode("SHOPIFY_BRAND_NOT_ELIGIBLE", 409)

    /** The brand already has another store connected. */
    val ALREADY_CONNECTED = ErrorCode("SHOPIFY_ALREADY_CONNECTED", 409)

    /** The store isn't connected to a brand (yet, or any more). */
    val NOT_CONNECTED = ErrorCode("SHOPIFY_NOT_CONNECTED", 409)

    /** The call didn't come from the Shopify app, or a webhook's signature is wrong (SHP-01). */
    val UNTRUSTED = ErrorCode("SHOPIFY_UNTRUSTED", 401)
}

/** A brand's connection code. */
data class LinkCodeView(
    val code: String,
    val expiresAt: Instant,
)

/** Install, link and uninstall. */
@Service
class ShopConnections(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val catalogue: CatalogueApi,
    private val cipher: DocumentCipher,
    private val accessor: ShopAccessor,
    private val admin: ShopifyAdmin,
    private val tasks: SyncQueue,
    private val products: ProductSync,
    private val settings: SettingsService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Records that [rawDomain] installed the app and handed over its offline [accessToken] (from the
     * Shopify app, after token exchange or OAuth). A reinstall replaces the token; a store that was
     * connected before comes back connected if its brand may still use Shopify. A [linkCode] carried in
     * the install link connects the store straight away.
     */
    @Transactional
    @Suppress("LongParameterList") // the token exchange's answer, field by field
    fun recordInstall(
        rawDomain: String,
        accessToken: String,
        scopes: String,
        linkCode: String?,
        expiresAt: Instant? = null,
        refreshToken: String? = null,
        refreshExpiresAt: Instant? = null,
    ): ShopRow {
        val domain = ShopDomain.normalise(rawDomain) ?: throw ValidationException("That isn't a myshopify.com store address.")
        if (accessToken.isBlank()) throw ValidationException("The access token is missing.")
        val previous = shops.findByDomain(domain, lock = true)
        val back = previous?.brandId?.let(catalogue::brand)?.takeIf(::eligible)
        val otherShop = back?.let { shops.activeForBrand(it.id) }?.takeIf { it.shopDomain != domain }
        val status = if (back != null && otherShop == null) ShopStatus.ACTIVE else ShopStatus.PENDING_LINK
        val token =
            StoredToken(
                token = cipher.encrypt(accessToken.toByteArray()),
                expiresAt = expiresAt,
                refreshToken = refreshToken?.ifBlank { null }?.let { cipher.encrypt(it.toByteArray()) },
                refreshExpiresAt = refreshExpiresAt,
            )
        val id = shops.saveInstall(domain, token, scopes, status)
        sync.log(id, previous?.cityId, LogKind.INSTALL, true, if (previous == null) "App installed" else "App installed again")
        refreshName(id)
        val shop = requireNotNull(shops.find(id))
        if (linkCode != null && shop.status != ShopStatus.ACTIVE) return link(domain, linkCode)
        if (shop.status == ShopStatus.ACTIVE) afterConnect(shop)
        return shop
    }

    /**
     * Ties the store [rawDomain] to the brand that made [rawCode] (pasted in the app inside Shopify).
     *
     * @throws DomainException LINK_CODE_INVALID, BRAND_NOT_ELIGIBLE or ALREADY_CONNECTED
     */
    @Transactional
    @Suppress("ThrowsCount") // one plain-language refusal per rule
    fun link(
        rawDomain: String,
        rawCode: String,
    ): ShopRow {
        val shop = shopByDomain(rawDomain, lock = true)
        if (shop.status == ShopStatus.INACTIVE) throw DomainException(ShopifyErrors.NOT_CONNECTED, "Please install the app again first.")
        val code = LinkCode.normalise(rawCode)?.let(shops::findLinkCode)
        if (code == null || code.usedAt != null || code.expiresAt.isBefore(Instant.now(clock))) {
            throw DomainException(
                ShopifyErrors.LINK_CODE_INVALID,
                "That code didn't work. Make a new one in the brand portal (Shopify page) and try again.",
            )
        }
        val brand = catalogue.brand(code.brandId) ?: throw NotFoundException("Brand", code.brandId)
        requireEligible(brand)
        shops.activeForBrand(brand.id)?.takeIf { it.id != shop.id }?.let {
            throw DomainException(
                ShopifyErrors.ALREADY_CONNECTED,
                "${brand.displayName} is already connected to ${it.shopDomain}. Uninstall the app there first.",
            )
        }
        if (shop.brandId != null && shop.brandId != brand.id && shop.status == ShopStatus.ACTIVE) {
            throw DomainException(ShopifyErrors.ALREADY_CONNECTED, "This store is already connected to another brand.")
        }
        shops.link(shop.id, brand.id, brand.cityId)
        shops.useLinkCode(code.code, shop.id)
        sync.log(shop.id, brand.cityId, LogKind.LINK, true, "Connected to ${brand.displayName}")
        val linked = requireNotNull(shops.find(shop.id))
        afterConnect(linked)
        return linked
    }

    /** SHP-05: the store removed the app. Syncing stops now; orders already imported still complete. */
    @Transactional
    fun uninstalled(rawDomain: String) {
        val shop = shops.findByDomain(ShopDomain.normalise(rawDomain) ?: return, lock = true) ?: return
        if (shop.status == ShopStatus.INACTIVE && shop.token == null) return
        shops.markUninstalled(shop.id)
        val dropped = sync.dropQueued(shop.id)
        sync.log(shop.id, shop.cityId, LogKind.UNINSTALL, true, "App uninstalled: syncing stopped ($dropped pending updates dropped)")
    }

    /**
     * A connection code for [brandId], valid for `shopify.linkCodeValidMinutes`.
     *
     * @throws DomainException BRAND_NOT_ELIGIBLE for an unverified or Storefront-plan brand (BRP-02)
     */
    @Transactional
    fun newLinkCode(
        brandId: BrandId,
        createdBy: String,
    ): LinkCodeView {
        val brand = catalogue.brand(brandId) ?: throw NotFoundException("Brand", brandId)
        requireEligible(brand)
        val minutes = settings.number(SettingKey.SHOPIFY_LINK_CODE_VALID_MINUTES, brand.cityId)
        val expires = Instant.now(clock).plus(Duration.ofMinutes(minutes.toLong()))
        val code = LinkCode.generate()
        shops.insertLinkCode(code, brand.id, brand.cityId, createdBy, expires)
        return LinkCodeView(code, expires)
    }

    /** The store with [rawDomain]. @throws NotFoundException if it never installed the app */
    fun shopByDomain(
        rawDomain: String,
        lock: Boolean = false,
    ): ShopRow {
        val domain = ShopDomain.normalise(rawDomain) ?: throw ValidationException("That isn't a myshopify.com store address.")
        return shops.findByDomain(domain, lock) ?: throw NotFoundException("Shopify store", domain)
    }

    // A newly connected store: read its products (auto-matching by barcode), register the delivery-rate
    // callback and push stock for the brand's city.
    private fun afterConnect(shop: ShopRow) {
        products.syncQuietly(shop)
        val now = Instant.now(clock)
        tasks.enqueue(shop, TaskKind.SETUP_CARRIER, "carrier:${shop.id}", emptyMap(), now)
        shop.cityId?.let { tasks.enqueueStockPush(shop, it, now) }
    }

    private fun refreshName(shopId: UUID) {
        val shop = shops.find(shopId) ?: return
        val access = accessor.access(shop) ?: return
        try {
            shops.setShopName(shopId, admin.shopName(access))
        } catch (e: ShopifyCallFailed) {
            log.warn("Could not read the name of {}: {}", shop.shopDomain, e.message)
        }
    }

    private fun eligible(brand: BrandSummary) = brand.status == BrandStatus.VERIFIED && brand.plan == BrandPlan.FULFIL

    private fun requireEligible(brand: BrandSummary) {
        if (brand.status != BrandStatus.VERIFIED) {
            throw DomainException(ShopifyErrors.BRAND_NOT_ELIGIBLE, "Shopify can be connected once ${brand.displayName} is verified.")
        }
        if (brand.plan != BrandPlan.FULFIL) {
            throw DomainException(
                ShopifyErrors.BRAND_NOT_ELIGIBLE,
                "Shopify is part of the Fulfil plan. You can switch plans from Billing.",
            )
        }
    }
}
