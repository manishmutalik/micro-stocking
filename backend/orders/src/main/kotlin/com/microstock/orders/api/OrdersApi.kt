// Public interface of the orders module (module 4) for other modules. Notifications reads the facts
// it needs to tell a customer about their order; the Shopify integration imports Fulfil orders.
// Rules: ORD-06 (a customer belongs to one brand), SHP-01, SHP-03.

package com.microstock.orders.api

import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import java.time.LocalDate
import java.time.LocalTime

/** What other modules may ask orders. */
interface OrdersApi {
    /**
     * The facts of one order needed to message its customer and brand, or null if there is no such
     * order. ORD-06: the customer's phone is used only to send this brand's order messages.
     */
    fun orderFacts(orderId: OrderId): OrderFacts?

    /**
     * `POST /orders/import` of the handover, called in-process by the Shopify integration: creates a paid
     * Fulfil order from a shop's order, holds its stock and hands it to dispatch. SHP-03: the whole order
     * is accepted or none of it (every step runs in one transaction). Importing the same [ImportOrderRequest.externalRef]
     * again returns the first order (SHP-01).
     *
     * @throws OrderImportRefused when the order can't be served; nothing is saved then
     */
    fun importOrder(request: ImportOrderRequest): ImportedOrder
}

/** Why an imported order can't be served (SHP-03). The brand then ships it themselves. */
enum class ImportRefusal(
    val label: String,
) {
    BRAND_NOT_ACTIVE("The brand isn't a verified Fulfil brand"),
    OUTSIDE_AREA("The address is outside every open delivery area"),
    UNKNOWN_ITEM("An item isn't one of the brand's active products"),
    NO_STOCK("No stockist near the address has every item in stock"),
}

/** The order was not imported, for [refusal]. */
class OrderImportRefused(
    val refusal: ImportRefusal,
    message: String = refusal.label,
) : RuntimeException(message)

/**
 * A shop order to import.
 *
 * @property externalRef the shop order's unique reference, e.g. `shopify:my-store.myshopify.com:5512345`
 * @property customerRef the shop's own customer reference; ORD-06/SHP-02: the customer belongs to [brandId] only
 * @property customerPhone the phone the rider calls (E.164)
 * @property location the delivery point on the map
 * @property deliveryOption `SAME_DAY` or `EXPRESS`
 * @property sourceLabel shown in the order history, e.g. "Shopify order #1042"
 */
data class ImportOrderRequest(
    val brandId: BrandId,
    val cityId: CityId,
    val externalRef: String,
    val customerRef: String,
    val customerPhone: String,
    val customerName: String?,
    val flat: String,
    val building: String,
    val landmark: String?,
    val location: GeoPoint,
    val deliveryOption: String,
    val instructions: String?,
    val sourceLabel: String,
    val lines: List<ImportOrderLine>,
)

/** One line of a shop order, priced as the shop charged it. */
data class ImportOrderLine(
    val skuId: SkuId,
    val quantity: Int,
    val unitPrice: Money,
)

/**
 * The imported order.
 *
 * @property created false when the shop order had been imported before (SHP-01)
 */
data class ImportedOrder(
    val orderId: OrderId,
    val orderCode: String,
    val trackingToken: String,
    val created: Boolean,
)

/**
 * One order as notifications sees it.
 *
 * @property orderCode the short code people read out, e.g. `#4F2A9C`
 * @property customerPhone the customer's verified phone (E.164)
 * @property trackingToken the secret part of the order's public tracking link
 * @property deliveryOption `SAME_DAY` or `EXPRESS`
 * @property status the order's current status, e.g. `PAID`
 */
data class OrderFacts(
    val orderId: OrderId,
    val cityId: CityId,
    val brandId: BrandId,
    val areaId: AreaId,
    val orderCode: String,
    val customerPhone: String,
    val customerName: String?,
    val trackingToken: String,
    val deliveryOption: String,
    val slotDate: LocalDate,
    val windowStart: LocalTime,
    val windowEnd: LocalTime,
    val total: Money,
    val itemCount: Int,
    val status: String,
    val channel: String = "STOREFRONT",
)
