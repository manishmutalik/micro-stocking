// Flow 6 (delivery options at checkout): Shopify asks for rates with the buyer's PIN code and cart; the
// network offers same-day and express only when it could deliver the whole cart there.
// Module: integration-shopify (module 9). Rules: SHP-03 (whole cart or nothing), ORD-04.

package com.microstock.shopify.application

import com.microstock.inventory.api.InventoryApi
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.application.ShopifyPayloads.text
import com.microstock.shopify.domain.OrderScreening
import com.microstock.shopify.domain.ShopDomain
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One rate in Shopify's carrier-service format.
 *
 * @property total_price in paise, as text (Shopify reads the currency's smallest unit)
 */
@Suppress("ConstructorParameterNaming") // Shopify's field names
data class ShippingRate(
    val service_name: String,
    val service_code: String,
    val total_price: String,
    val description: String,
    val currency: String = "INR",
)

/** The answer to Shopify's rate request. */
data class RatesResponse(
    val rates: List<ShippingRate>,
)

/** Works out the rates for one checkout. */
@Service
class DeliveryRates(
    private val shops: JdbcShops,
    private val areas: AreaLocator,
    private val cities: CityDirectory,
    private val inventory: InventoryApi,
    private val settings: SettingsService,
    private val properties: ShopifyProperties,
    private val clock: Clock,
) {
    /**
     * Rates for Shopify's request [body] (`{"rate": {...}}`) from [rawDomain]. No rates (the brand's own
     * shipping only) when the store isn't connected, the PIN code isn't served by an open area, an item
     * isn't matched or no one area has stock of every item.
     */
    @Transactional(readOnly = true)
    fun rates(
        rawDomain: String,
        body: JsonNode,
    ): RatesResponse {
        val shop = ShopDomain.normalise(rawDomain)?.let(shops::findByDomain)?.takeIf { it.status == ShopStatus.ACTIVE } ?: return NONE
        val cityId = shop.cityId ?: return NONE
        val rate = body["rate"] ?: return NONE
        val destination = rate["destination"] ?: return NONE
        if (!destination.text("country").equals("IN", ignoreCase = true)) return NONE
        val zip = destination.text("postal_code")?.filter { it.isDigit() } ?: return NONE
        val open = areas.areasForPostcode(cityId, zip).filter { it.status == "OPEN" }
        if (open.isEmpty()) return NONE

        val skuByVariant = shops.skuMap(shop.id).mapKeys { it.key.substringAfterLast('/') }
        val wanted = mutableMapOf<SkuId, Int>()
        rate["items"]?.filter { it["requires_shipping"]?.asBoolean() != false }?.forEach { item ->
            val sku = item.text("variant_id")?.let(skuByVariant::get) ?: return NONE
            wanted.merge(sku, item["quantity"]?.asInt() ?: 0, Int::plus)
        }
        if (wanted.isEmpty()) return NONE
        if (open.none { area -> servable(area.id, wanted) }) return NONE
        return RatesResponse(offers(shop, cityId))
    }

    private fun servable(
        areaId: AreaId,
        wanted: Map<SkuId, Int>,
    ) = wanted.all { (sku, quantity) -> inventory.availability(sku, areaId) >= quantity }

    // A rate the brand set wins; otherwise the network's own fees, so the brand isn't out of pocket.
    private fun offers(
        shop: ShopRow,
        cityId: CityId,
    ): List<ShippingRate> {
        val deliveryFee = settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, cityId).paise
        val expressFee = settings.money(SettingKey.DELIVERY_EXPRESS_FEE, cityId).paise
        val result = mutableListOf<ShippingRate>()
        if (shop.offerSameDay) {
            result +=
                ShippingRate(
                    service_name = properties.carrierName,
                    service_code = OrderScreening.SAME_DAY_RATE_CODE,
                    total_price = (shop.sameDayRatePaise ?: deliveryFee).toString(),
                    description = sameDayWhen(cityId),
                )
        }
        if (shop.offerExpress) {
            result +=
                ShippingRate(
                    service_name = "Express delivery",
                    service_code = OrderScreening.EXPRESS_RATE_CODE,
                    total_price = (shop.expressRatePaise ?: (deliveryFee + expressFee)).toString(),
                    description = "Within 2 hours",
                )
        }
        return result
    }

    // ORD-04: today's window until the cut-off (`dispatch.planLeadMinutes` before it starts), then tomorrow's.
    private fun sameDayWhen(cityId: CityId): String {
        val zone = cities.city(cityId)?.timezone ?: return "Same day"
        val window = settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW, cityId)
        val lead = (settings.numberOrNull(SettingKey.DISPATCH_PLAN_LEAD_MINUTES, cityId) ?: 0).toLong()
        val now = ZonedDateTime.now(clock.withZone(zone))
        val cutOff =
            now
                .toLocalDate()
                .atTime(window.start)
                .atZone(zone)
                .minus(Duration.ofMinutes(lead))
        val day = if (now.isBefore(cutOff)) "Today" else "Tomorrow"
        val format = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        return "$day, ${window.start.format(format)} to ${window.end.format(format)}"
    }

    private companion object {
        val NONE = RatesResponse(emptyList())
    }
}
