// Flow 3 (orders in): which Shopify orders the network can take, decided before anything is saved.
// Module: integration-shopify (module 9). Rules: SHP-03 (all or nothing), ORD-02 (prepaid only).

package com.microstock.shopify.domain

import java.util.UUID

/** A Shopify order as the `orders/create` and `orders/paid` webhooks describe it (the fields used here). */
data class ShopifyOrder(
    val id: String,
    val name: String,
    val financialStatus: String?,
    val cancelled: Boolean,
    val currency: String?,
    val customerId: String?,
    val email: String?,
    val phone: String?,
    val shippingAddress: ShopifyAddress?,
    val lines: List<ShopifyLine>,
    val shippingCodes: List<String>,
    val note: String?,
)

/** The order's shipping address. Shopify places most addresses on the map itself (latitude, longitude). */
data class ShopifyAddress(
    val name: String?,
    val address1: String?,
    val address2: String?,
    val city: String?,
    val zip: String?,
    val countryCode: String?,
    val phone: String?,
    val latitude: Double?,
    val longitude: Double?,
)

/** One line item; [unitPricePaise] is what the customer paid per unit after line discounts. */
data class ShopifyLine(
    val variantId: String?,
    val title: String,
    val quantity: Int,
    val unitPricePaise: Long?,
    val requiresShipping: Boolean,
)

/** Why the network doesn't take a Shopify order; the brand ships it themselves (SHP-03). */
enum class SkipReason(
    val label: String,
) {
    NOT_PAID("The order isn't paid yet (the network only delivers prepaid orders)"),
    CANCELLED("The order was cancelled on Shopify"),
    NOT_RUPEES("The order isn't in Indian rupees"),
    NO_ADDRESS("The order has no shipping address"),
    NOT_INDIA("The address isn't in India"),
    NO_MAP_LOCATION("Shopify couldn't place the address on the map"),
    NO_PHONE("There's no mobile number for the rider to call"),
    UNMAPPED_ITEM("An item isn't matched to one of your products"),
    BAD_PRICE("An item has no usable price"),
    NOTHING_TO_SHIP("Nothing in the order needs shipping"),
    OUTSIDE_AREA("The address is outside every open delivery area"),
    NO_STOCK("No stockist near the address has every item in stock"),
    BRAND_NOT_ACTIVE("The brand isn't a verified Fulfil brand"),
    UNKNOWN_ITEM("An item isn't one of the brand's active products"),
}

/** The outcome of screening. */
sealed interface Screening {
    /** Every line maps to a SKU and the order can go to `POST /orders/import`. */
    data class Accept(
        val phone: String,
        val latitude: Double,
        val longitude: Double,
        val lines: List<AcceptedLine>,
        val express: Boolean,
    ) : Screening

    /** The order stays with the brand, for [reason]; [detail] names the items or values involved. */
    data class Skip(
        val reason: SkipReason,
        val detail: String? = null,
    ) : Screening
}

/** A line the network will deliver, matched to the brand's SKU. */
data class AcceptedLine(
    val skuId: UUID,
    val quantity: Int,
    val unitPricePaise: Long,
)

/** Decides whether a Shopify order is the network's to deliver. */
object OrderScreening {
    /** Shipping line code of the express rate the app offers at checkout (flow 6). */
    const val EXPRESS_RATE_CODE = "MICROSTOCK_EXPRESS"

    /** Shipping line code of the same-day rate. */
    const val SAME_DAY_RATE_CODE = "MICROSTOCK_SAME_DAY"

    /**
     * Screens [order] against the shop's variant→SKU map [skuByVariant] (variant IDs as Shopify's numeric
     * IDs). SHP-03: one unmatched or unpriced line means the whole order stays with the brand.
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    fun screen(
        order: ShopifyOrder,
        skuByVariant: Map<String, UUID>,
    ): Screening {
        if (order.cancelled) return Screening.Skip(SkipReason.CANCELLED)
        if (order.financialStatus?.lowercase() != "paid") return Screening.Skip(SkipReason.NOT_PAID, order.financialStatus)
        if (!order.currency.equals("INR", ignoreCase = true)) return Screening.Skip(SkipReason.NOT_RUPEES, order.currency)
        val shipped = order.lines.filter { it.requiresShipping && it.quantity > 0 }
        if (shipped.isEmpty()) return Screening.Skip(SkipReason.NOTHING_TO_SHIP)
        val address = order.shippingAddress ?: return Screening.Skip(SkipReason.NO_ADDRESS)
        if (!address.countryCode.equals("IN", ignoreCase = true)) return Screening.Skip(SkipReason.NOT_INDIA, address.countryCode)

        val unmapped = shipped.filter { it.variantId == null || it.variantId !in skuByVariant }
        if (unmapped.isNotEmpty()) return Screening.Skip(SkipReason.UNMAPPED_ITEM, unmapped.joinToString(", ") { it.title })
        val unpriced = shipped.filter { (it.unitPricePaise ?: 0) <= 0 }
        if (unpriced.isNotEmpty()) return Screening.Skip(SkipReason.BAD_PRICE, unpriced.joinToString(", ") { it.title })

        val latitude = address.latitude
        val longitude = address.longitude
        if (latitude == null || longitude == null) return Screening.Skip(SkipReason.NO_MAP_LOCATION)
        val phone =
            IndianPhone.normalise(address.phone) ?: IndianPhone.normalise(order.phone)
                ?: return Screening.Skip(SkipReason.NO_PHONE)

        // The same variant on two lines (e.g. a gift line) is one SKU line with both quantities.
        val lines =
            shipped
                .groupBy { requireNotNull(skuByVariant[it.variantId]) to requireNotNull(it.unitPricePaise) }
                .map { (key, group) -> AcceptedLine(key.first, group.sumOf { it.quantity }, key.second) }
        return Screening.Accept(phone, latitude, longitude, lines, express = EXPRESS_RATE_CODE in order.shippingCodes)
    }
}
