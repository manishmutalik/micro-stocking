// What the brand sees and changes about its Shopify connection: status, variant matching, delivery options,
// city locations, recent orders and sync errors. Used by the brand portal (`shopify` feature) and by the
// settings screen inside Shopify. Module: integration-shopify (module 9). Rules: BRP-01 / IDN-03, BRP-02.

package com.microstock.shopify.application

import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuStatus
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.LogRow
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/**
 * The connection as the brand sees it.
 *
 * @property eligible BRP-02: false for unverified or Storefront-plan brands, with [eligibilityNote] saying why
 * @property installUrl where the brand installs the app on their store (null until the app is published)
 * @property status `PENDING_LINK`, `ACTIVE` or `INACTIVE`; null when no store was ever connected
 */
data class ShopifyConnectionView(
    val eligible: Boolean,
    val eligibilityNote: String?,
    val installUrl: String?,
    val status: String?,
    val brandName: String?,
    val shopDomain: String?,
    val shopName: String?,
    val linkedAt: Instant?,
    val uninstalledAt: Instant?,
    /** The app must fetch a new access token from Shopify the next time the store opens it (ADR 0018). */
    val needsToken: Boolean,
    val variantCount: Int,
    val mappedCount: Int,
    val deliveryOptions: DeliveryOptionsView?,
    val locations: List<CityLocationView>,
    val recentOrders: List<ShopifyOrderView>,
    val syncErrors: List<SyncLogView>,
    val activity: List<SyncLogView>,
)

/**
 * Delivery options at the store's checkout. A null rate means the network's fee ([defaultSameDayPaise],
 * [defaultExpressPaise]).
 */
data class DeliveryOptionsView(
    val offerSameDay: Boolean,
    val offerExpress: Boolean,
    val sameDayRatePaise: Long?,
    val expressRatePaise: Long?,
    val defaultSameDayPaise: Long,
    val defaultExpressPaise: Long,
    val active: Boolean,
)

/** Body for changing the delivery options. */
data class DeliveryOptionsInput(
    val offerSameDay: Boolean,
    val offerExpress: Boolean,
    val sameDayRatePaise: Long? = null,
    val expressRatePaise: Long? = null,
)

/** The Shopify location holding one city's stock. */
data class CityLocationView(
    val cityId: CityId,
    val cityName: String,
    val locationGid: String?,
    val locationName: String?,
)

/** A Shopify location the brand may pick. */
data class LocationOptionView(
    val locationGid: String,
    val name: String,
)

/** A Shopify order and what happened to it. */
data class ShopifyOrderView(
    val shopifyOrderName: String,
    val status: String,
    val orderId: OrderId?,
    val reason: String?,
    val tracking: String,
    val cancelledOnShop: Boolean,
    val createdAt: Instant,
)

/** A sync log line. */
data class SyncLogView(
    val kind: String,
    val ok: Boolean,
    val message: String,
    val at: Instant,
)

/** A Shopify variant and the SKU it is matched to. */
data class VariantView(
    val variantGid: String,
    val productTitle: String,
    val variantTitle: String?,
    val sku: String?,
    val barcode: String?,
    val pricePaise: Long?,
    val skuId: SkuId?,
    val skuLabel: String?,
    val matchedBy: String?,
)

/** One of the brand's products a variant can be matched to. */
data class SkuOptionView(
    val id: SkuId,
    val label: String,
    val barcode: String,
)

/** The variant list with the products to match against. */
data class VariantMappingView(
    val variants: List<VariantView>,
    val skus: List<SkuOptionView>,
)

/** Connection views and changes. Callers check who may act on the shop first. */
@Service
class ShopifySettings(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val catalogue: CatalogueApi,
    private val cities: CityDirectory,
    private val admin: ShopifyAdmin,
    private val accessor: ShopAccessor,
    private val products: ProductSync,
    private val queue: SyncQueue,
    private val settings: SettingsService,
    private val properties: ShopifyProperties,
    private val clock: Clock,
) {
    /** The brand's connection (or why it can't connect yet). */
    @Transactional(readOnly = true)
    fun forBrand(brandId: BrandId): ShopifyConnectionView {
        val brand = catalogue.brand(brandId) ?: throw NotFoundException("Brand", brandId)
        val note =
            when {
                brand.status != BrandStatus.VERIFIED -> "Shopify can be connected once your brand is verified."
                brand.plan != BrandPlan.FULFIL -> "Shopify is part of the Fulfil plan. You can switch plans from Billing."
                else -> null
            }
        val shop = shops.latestForBrand(brandId)
        return view(shop, note == null, note, brand.cityId)
    }

    /** The connection of [shop] (the settings screen inside Shopify). */
    @Transactional(readOnly = true)
    fun forShop(shop: ShopRow): ShopifyConnectionView = view(shop, shop.status == ShopStatus.ACTIVE, null, shop.cityId)

    /** The shop's variants with their matches, and the brand's active products to match against. */
    @Transactional(readOnly = true)
    fun variants(shop: ShopRow): VariantMappingView {
        val brandId = shop.brandId ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Connect the store to a brand first.")
        val skus = catalogue.skusOfBrand(brandId)
        val labels = skus.associate { it.id to "${it.name} · ${it.packSize}" }
        val variants =
            shops.variants(shop.id).map {
                VariantView(
                    it.variantGid,
                    it.productTitle,
                    it.variantTitle,
                    it.sku,
                    it.barcode,
                    it.pricePaise,
                    it.skuId,
                    it.skuId?.let(labels::get),
                    it.matchedBy,
                )
            }
        val options = skus.filter { it.status == SkuStatus.ACTIVE }.map { SkuOptionView(it.id, "${it.name} · ${it.packSize}", it.barcode) }
        return VariantMappingView(variants, options)
    }

    /** Reads the store's products again (and matches new ones by barcode). */
    @Transactional
    fun syncProducts(shop: ShopRow): ProductSyncResult =
        try {
            products.sync(requireActive(shop))
        } catch (e: ShopifyCallFailed) {
            throw unreachable(e)
        }

    /** Matches a variant to a product, or unmatches it when [skuId] is null. */
    @Transactional
    fun map(
        shop: ShopRow,
        variantGid: String,
        skuId: SkuId?,
    ): VariantMappingView {
        products.map(requireActive(shop), variantGid, skuId)
        return variants(shop)
    }

    /** Changes the delivery options at the store's checkout (flow 6). */
    @Transactional
    fun setDeliveryOptions(
        shop: ShopRow,
        input: DeliveryOptionsInput,
    ): ShopifyConnectionView {
        requireActive(shop)
        listOf(input.sameDayRatePaise, input.expressRatePaise).forEach {
            if (it != null && it < 0) throw ValidationException("A delivery price can't be below zero.")
        }
        shops.setDeliveryOptions(shop.id, input.offerSameDay, input.offerExpress, input.sameDayRatePaise, input.expressRatePaise)
        sync.log(shop.id, shop.cityId, LogKind.SETTINGS, true, "Checkout delivery options changed")
        return forShop(requireNotNull(shops.find(shop.id)))
    }

    /** The store's locations, to pick the one holding a city's stock. */
    fun locationOptions(shop: ShopRow): List<LocationOptionView> {
        val access =
            accessor.access(requireActive(shop)) ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Please install the app again.")
        return try {
            admin.locations(access).filter { it.active }.map { LocationOptionView(it.locationGid, it.name) }
        } catch (e: ShopifyCallFailed) {
            throw unreachable(e)
        }
    }

    /** Picks the Shopify location that holds [cityId]'s stock, and pushes the stock there. */
    @Transactional
    fun setLocation(
        shop: ShopRow,
        cityId: CityId,
        locationGid: String,
    ): ShopifyConnectionView {
        val option =
            locationOptions(shop).firstOrNull { it.locationGid == locationGid } ?: throw NotFoundException("Shopify location", locationGid)
        shops.setLocation(shop.id, cityId, option.locationGid, option.name)
        sync.log(shop.id, cityId, LogKind.SETTINGS, true, "Shopify location \"${option.name}\" now holds this city's stock")
        queue.enqueueStockPush(shop, cityId, Instant.now(clock))
        return forShop(shop)
    }

    /** Pushes stock now instead of waiting for the next change. */
    @Transactional
    fun pushStockNow(shop: ShopRow) {
        val cityId = requireActive(shop).cityId ?: return
        queue.enqueueStockPush(shop, cityId, Instant.now(clock))
    }

    // The brand sees Shopify's reason; the cause stays on the exception for the logs.
    private fun unreachable(e: ShopifyCallFailed) =
        DomainException(ShopifyErrors.NOT_CONNECTED, "Shopify couldn't be reached: ${e.message}. Please try again.", cause = e)

    private fun requireActive(shop: ShopRow): ShopRow {
        if (shop.status != ShopStatus.ACTIVE || shop.brandId == null) {
            throw DomainException(ShopifyErrors.NOT_CONNECTED, "This store isn't connected to Micro Stockist.")
        }
        return shop
    }

    private fun view(
        shop: ShopRow?,
        eligible: Boolean,
        note: String?,
        cityId: CityId?,
    ): ShopifyConnectionView {
        val variants = shop?.let { shops.variants(it.id) } ?: emptyList()
        val locations = shop?.let { shops.locations(it.id) } ?: emptyList()
        val cityLocations =
            listOfNotNull(cityId).map { city ->
                val chosen = locations.firstOrNull { it.cityId == city }
                CityLocationView(city, cities.city(city)?.name ?: "City", chosen?.locationGid, chosen?.locationName)
            }
        return ShopifyConnectionView(
            eligible = eligible,
            eligibilityNote = note,
            installUrl = properties.installUrl.ifBlank { null },
            status = shop?.status?.name,
            brandName = shop?.brandId?.let(catalogue::brand)?.displayName,
            shopDomain = shop?.shopDomain,
            shopName = shop?.shopName,
            linkedAt = shop?.linkedAt,
            uninstalledAt = shop?.uninstalledAt,
            needsToken = needsToken(shop),
            variantCount = variants.size,
            mappedCount = variants.count { it.skuId != null },
            deliveryOptions = shop?.let { s -> cityId?.let { deliveryOptions(s, it) } },
            locations = cityLocations,
            recentOrders = shop?.let { orders(it) } ?: emptyList(),
            syncErrors = shop?.let { s -> sync.recentLog(s.id, errorsOnly = true, limit = LOG_LINES).map(::logView) } ?: emptyList(),
            activity = shop?.let { s -> sync.recentLog(s.id, errorsOnly = false, limit = LOG_LINES).map(::logView) } ?: emptyList(),
        )
    }

    private fun needsToken(shop: ShopRow?): Boolean = shop != null && accessor.needsToken(shop)

    private fun deliveryOptions(
        shop: ShopRow,
        cityId: CityId,
    ): DeliveryOptionsView {
        val delivery = settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, cityId).paise
        val express = settings.money(SettingKey.DELIVERY_EXPRESS_FEE, cityId).paise
        return DeliveryOptionsView(
            shop.offerSameDay,
            shop.offerExpress,
            shop.sameDayRatePaise,
            shop.expressRatePaise,
            delivery,
            delivery + express,
            active = shop.carrierServiceId != null,
        )
    }

    private fun orders(shop: ShopRow) =
        sync.recentLinks(shop.id, ORDER_LINES).map {
            ShopifyOrderView(
                it.shopifyOrderName,
                it.status.name,
                it.orderId,
                it.reason,
                it.trackingState.name,
                it.cancelledOnShop,
                it.createdAt,
            )
        }

    private fun logView(row: LogRow) = SyncLogView(row.kind.name, row.ok, row.message, row.at)

    private companion object {
        const val LOG_LINES = 20
        const val ORDER_LINES = 20
    }
}
