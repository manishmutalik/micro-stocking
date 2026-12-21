// Storefront carts and delivery quotes. Module: orders (module 4).
// Rules: ORD-01, ORD-03, ORD-04, CAT-02, CAT-03, CAT-04, STF-02, STF-03.

package com.microstock.orders.application

import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuStatus
import com.microstock.catalogue.api.StorefrontSummary
import com.microstock.inventory.api.InventoryApi
import com.microstock.orders.domain.DeliveryOption
import com.microstock.orders.domain.FeePolicy
import com.microstock.orders.domain.Price
import com.microstock.orders.domain.PricedLine
import com.microstock.orders.domain.Pricing
import com.microstock.orders.domain.PricingSettings
import com.microstock.orders.infrastructure.CartLineRow
import com.microstock.orders.infrastructure.CartRow
import com.microstock.orders.infrastructure.JdbcCarts
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.AreaSummary
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CartId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.ZonedDateTime

/** A requested cart line. */
data class CartLineInput(
    val skuId: SkuId,
    val quantity: Int,
)

/**
 * One cart line, priced from the catalogue now (STF-03: the Storefront never computes money).
 *
 * @property available false when the SKU was deactivated since it was added; it can't be checked out
 */
data class CartLineView(
    val skuId: SkuId,
    val name: String,
    val packSize: String,
    val unitPricePaise: Long,
    val mrpPaise: Long,
    val quantity: Int,
    val lineTotalPaise: Long,
    val available: Boolean,
)

/** A cart as the Storefront shows it. */
data class CartView(
    val id: CartId,
    val brandSlug: String,
    val status: String,
    val lines: List<CartLineView>,
    val itemCount: Int,
    val itemsPaise: Long,
)

/**
 * A delivery option the customer can pick (ORD-04).
 *
 * @property label e.g. "Today, 6–9 pm" or "Express, within 2 hours"
 * @property feePaise what the option adds on top of the delivery fee (express only)
 */
data class DeliveryOptionView(
    val option: DeliveryOption,
    val label: String,
    val feePaise: Long,
)

/**
 * A full price for the cart (`POST /carts/{id}/quote`).
 *
 * @property serviceable false when a location was given and no open area covers it (ORD-04, STF-02)
 * @property areaName the delivery area covering the location, when one was given and it is served
 * @property deliveryFeePaise the delivery fee the customer pays (ORD-03, CAT-04)
 * @property freeDeliveryFromPaise order value from which the customer pays no delivery fee, if ever
 * @property shortLines SKUs with fewer units in the area than requested (only when a location was given)
 * @property message one plain line to show when the cart can't be checked out as it is
 */
data class QuoteView(
    val cart: CartView,
    val serviceable: Boolean,
    val areaName: String?,
    val options: List<DeliveryOptionView>,
    val selectedOption: DeliveryOption,
    val itemsPaise: Long,
    val deliveryFeePaise: Long,
    val expressFeePaise: Long,
    val totalPaise: Long,
    val freeDeliveryFromPaise: Long?,
    val shortLines: List<SkuId>,
    val message: String?,
)

/** Cart use cases for the Storefront (module 10). */
@Service
class CartService(
    private val carts: JdbcCarts,
    private val catalogue: CatalogueApi,
    private val inventory: InventoryApi,
    private val settings: SettingsService,
    private val areas: AreaLocator,
    private val cities: CityDirectory,
    private val clock: Clock,
) {
    /**
     * Creates a cart on the store [slug] with [lines].
     *
     * @throws NotFoundException for an unknown or unverified brand (CAT-02)
     * @throws ValidationException if a line is another brand's SKU (ORD-01) or not for sale
     */
    @Transactional
    fun create(
        slug: String,
        lines: List<CartLineInput>,
    ): CartView {
        val store = catalogue.storefrontBySlug(slug) ?: throw NotFoundException("Store", slug)
        val cart = CartRow(CartId.new(), store.cityId, store.brandId, OPEN)
        carts.create(cart)
        carts.replaceLines(cart.id, validLines(store, lines))
        return view(cart, store)
    }

    /** The cart. @throws NotFoundException if there is none */
    @Transactional(readOnly = true)
    fun get(id: CartId): CartView {
        val cart = carts.find(id) ?: throw NotFoundException("Cart", id)
        return view(cart, storeOf(cart))
    }

    /**
     * Replaces the cart's lines; a quantity of zero removes a line.
     *
     * @throws DomainException with [ErrorCode.CONFLICT] if the cart was already checked out
     * @throws ValidationException if a line is another brand's SKU (ORD-01) or not for sale
     */
    @Transactional
    fun update(
        id: CartId,
        lines: List<CartLineInput>,
    ): CartView {
        val cart = carts.find(id) ?: throw NotFoundException("Cart", id)
        if (cart.status !=
            OPEN
        ) {
            throw DomainException(ErrorCode.CONFLICT, "This order was already placed. Start a new cart from the store page.")
        }
        val store = storeOf(cart)
        carts.replaceLines(id, validLines(store, lines))
        return view(cart, store)
    }

    /**
     * Prices the cart for [option] (ORD-03, ORD-04). With a [location], checks that an open area covers
     * it (STF-02: before payment) and that the area has the stock.
     */
    @Transactional(readOnly = true)
    fun quote(
        id: CartId,
        option: DeliveryOption,
        location: GeoPoint?,
    ): QuoteView {
        val cart = carts.find(id) ?: throw NotFoundException("Cart", id)
        val store = storeOf(cart)
        val view = view(cart, store)
        val area = location?.let { areas.areaContaining(cart.cityId, it) }?.takeIf { it.status == "OPEN" }
        val serviceable = location == null || area != null
        val price = price(cart.cityId, store, view, option)
        val short = area?.let { shortLines(view, it) }.orEmpty()
        return QuoteView(
            view,
            serviceable,
            area?.name,
            options(cart.cityId),
            option,
            price.items.paise,
            price.customerDeliveryFee.paise,
            price.expressFee.paise,
            price.total.paise,
            price.freeDeliveryFrom?.paise,
            short,
            message(view, serviceable, short),
        )
    }

    /** Prices a cart view; used by checkout too so both always agree. */
    fun price(
        cityId: CityId,
        store: StorefrontSummary,
        cart: CartView,
        option: DeliveryOption,
    ): Price =
        Pricing.price(
            cart.lines.filter { it.available }.map { PricedLine(Money(it.unitPricePaise), it.quantity) },
            FeePolicy.of(store.deliveryFeePolicy, store.absorbAbove),
            pricingSettings(cityId),
            option,
        )

    /** The Business settings that price orders in [cityId] (ORD-05 stores them on each order). */
    fun pricingSettings(cityId: CityId) =
        PricingSettings(
            settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, cityId),
            settings.money(SettingKey.DELIVERY_EXPRESS_FEE, cityId),
            settings.money(SettingKey.DELIVERY_SMALL_ORDER_THRESHOLD, cityId),
        )

    /** The same-day slot an order placed now in [cityId] gets. */
    fun sameDaySlot(cityId: CityId): Pricing.Slot {
        val zone = cities.city(cityId)?.timezone ?: error("Unknown city $cityId")
        return Pricing.sameDaySlot(
            ZonedDateTime.now(clock.withZone(zone)),
            settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW, cityId),
            // ORD-04 / DSP-04: orders close `dispatch.planLeadMinutes` before the window starts.
            java.time.Duration.ofMinutes((settings.numberOrNull(SettingKey.DISPATCH_PLAN_LEAD_MINUTES, cityId) ?: 0).toLong()),
        )
    }

    /** A verified brand's Storefront by its address. @throws NotFoundException otherwise (CAT-02) */
    fun storeBySlug(slug: String): StorefrontSummary = catalogue.storefrontBySlug(slug) ?: throw NotFoundException("Store", slug)

    /** The cart's Storefront; a brand that is no longer verified can't take orders (CAT-02). */
    fun storeOf(cart: CartRow): StorefrontSummary {
        val store = catalogue.storefront(cart.brandId) ?: throw NotFoundException("Store", cart.brandId)
        if (store.status != BrandStatus.VERIFIED) throw NotFoundException("Store", store.slug)
        return store
    }

    /** The cart's lines priced from the catalogue now. */
    fun view(
        cart: CartRow,
        store: StorefrontSummary,
    ): CartView {
        val lines =
            carts.lines(cart.id).mapNotNull { line ->
                val sku = catalogue.sku(line.skuId) ?: return@mapNotNull null
                CartLineView(
                    sku.id,
                    sku.name,
                    sku.packSize,
                    sku.sellingPrice.paise,
                    sku.mrp.paise,
                    line.quantity,
                    (sku.sellingPrice * line.quantity).paise,
                    sku.status == SkuStatus.ACTIVE,
                )
            }
        val counted = lines.filter { it.available }
        return CartView(cart.id, store.slug, cart.status, lines, counted.sumOf { it.quantity }, counted.sumOf { it.lineTotalPaise })
    }

    private fun options(cityId: CityId): List<DeliveryOptionView> =
        listOf(
            DeliveryOptionView(DeliveryOption.SAME_DAY, sameDaySlot(cityId).label, 0),
            DeliveryOptionView(
                DeliveryOption.EXPRESS,
                "Express, within 2 hours",
                settings.money(SettingKey.DELIVERY_EXPRESS_FEE, cityId).paise,
            ),
        )

    private fun shortLines(
        cart: CartView,
        area: AreaSummary,
    ): List<SkuId> = cart.lines.filter { it.available && inventory.availability(it.skuId, area.id) < it.quantity }.map { it.skuId }

    private fun message(
        cart: CartView,
        serviceable: Boolean,
        short: List<SkuId>,
    ): String? =
        when {
            cart.itemCount == 0 -> "Your cart is empty."
            !serviceable -> "We don't deliver to this address yet. Please try another address in Pune."
            short.isNotEmpty() -> "Some items don't have enough stock near you. Please lower the quantity."
            else -> null
        }

    // ORD-01 / CAT-03: only this brand's active SKUs; quantities are merged per SKU, zero removes.
    private fun validLines(
        store: StorefrontSummary,
        lines: List<CartLineInput>,
    ): List<CartLineRow> {
        val merged = linkedMapOf<SkuId, Int>()
        lines.forEach { merged[it.skuId] = (merged[it.skuId] ?: 0) + it.quantity }
        return merged.filterValues { it != 0 }.map { (skuId, quantity) ->
            if (quantity !in 1..MAX_QUANTITY) throw ValidationException("Please choose between 1 and $MAX_QUANTITY of each item.")
            val sku = catalogue.sku(skuId)
            if (sku == null || sku.brandId != store.brandId) {
                throw ValidationException("This cart can only hold ${store.displayName} products.", mapOf("skuId" to skuId.toString()))
            }
            if (sku.status !=
                SkuStatus.ACTIVE
            ) {
                throw ValidationException("${sku.name} is no longer sold.", mapOf("skuId" to skuId.toString()))
            }
            CartLineRow(skuId, quantity)
        }
    }

    private companion object {
        const val OPEN = "OPEN"

        // A guard against typing mistakes, not a business limit.
        const val MAX_QUANTITY = 99
    }
}
