// Reads Shopify's webhook and rate-request JSON into the integration's own types.
// Module: integration-shopify (module 9).

package com.microstock.shopify.application

import com.microstock.shopify.domain.ShopifyAddress
import com.microstock.shopify.domain.ShopifyLine
import com.microstock.shopify.domain.ShopifyMoney
import com.microstock.shopify.domain.ShopifyOrder
import tools.jackson.databind.JsonNode

/** Parses Shopify payloads (REST-style JSON, as webhooks deliver them). */
object ShopifyPayloads {
    /** The body of an orders webhook (create, paid, cancelled). */
    fun order(json: JsonNode): ShopifyOrder {
        val address = json["shipping_address"]?.takeUnless { it.isNull }
        return ShopifyOrder(
            id = requireNotNull(json.text("id")) { "Order without an id" },
            name = json.text("name") ?: "#${json.text("order_number") ?: json.text("id")}",
            financialStatus = json.text("financial_status"),
            cancelled = json.text("cancelled_at") != null,
            currency = json.text("currency"),
            customerId = json["customer"]?.text("id"),
            email = json.text("email") ?: json["customer"]?.text("email"),
            phone = json.text("phone") ?: json["customer"]?.text("phone"),
            shippingAddress =
                address?.let {
                    ShopifyAddress(
                        name =
                            it.text(
                                "name",
                            ) ?: listOfNotNull(it.text("first_name"), it.text("last_name")).joinToString(" ").ifBlank { null },
                        address1 = it.text("address1"),
                        address2 = it.text("address2"),
                        city = it.text("city"),
                        zip = it.text("zip"),
                        countryCode = it.text("country_code"),
                        phone = it.text("phone"),
                        latitude = it.decimal("latitude"),
                        longitude = it.decimal("longitude"),
                    )
                },
            lines = json["line_items"]?.toList()?.map(::line) ?: emptyList(),
            shippingCodes = json["shipping_lines"]?.mapNotNull { it.text("code") } ?: emptyList(),
            note = json.text("note"),
        )
    }

    // The unit price after line discounts when it divides evenly into paise, else the list price.
    private fun line(json: JsonNode): ShopifyLine {
        val quantity = json["quantity"]?.asInt() ?: 0
        val listPrice = ShopifyMoney.paise(json.text("price"))
        val discount = json["discount_allocations"]?.sumOf { ShopifyMoney.paise(it.text("amount")) ?: 0L } ?: 0L
        val discounted = listPrice?.takeIf { quantity > 0 && discount > 0 }?.let { it * quantity - discount }
        val unit = if (discounted != null && discounted % quantity == 0L) discounted / quantity else listPrice
        return ShopifyLine(
            variantId = json.text("variant_id"),
            title = listOfNotNull(json.text("title"), json.text("variant_title")).joinToString(" · ").ifBlank { "Item" },
            quantity = quantity,
            unitPricePaise = unit,
            requiresShipping = json["requires_shipping"]?.asBoolean() ?: true,
        )
    }

    /** A field as text, or null when missing, null or blank (numbers come back as their digits). */
    fun JsonNode.text(field: String): String? = this[field]?.takeUnless { it.isNull }?.asString()?.ifBlank { null }

    private fun JsonNode.decimal(field: String): Double? = this[field]?.takeUnless { it.isNull }?.asString()?.toDoubleOrNull()
}
