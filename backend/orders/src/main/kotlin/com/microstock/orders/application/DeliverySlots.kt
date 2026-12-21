// When an order will be delivered, for Storefront checkouts and Shopify imports alike.
// Module: orders (module 4). Rules: ORD-04 (same-day window and cut-off, express within two hours).

package com.microstock.orders.application

import com.microstock.orders.domain.DeliveryOption
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.CityId
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Works out an order's delivery window. */
@Component
class DeliverySlots(
    private val cartService: CartService,
    private val cities: CityDirectory,
    private val clock: Clock,
) {
    /** ORD-04: same-day orders get the next open window; express gets the next two hours. */
    fun slot(
        cityId: CityId,
        option: DeliveryOption,
    ): Pair<ZonedDateTime, ZonedDateTime> {
        val zone = cities.city(cityId)?.timezone ?: error("Unknown city $cityId")
        return when (option) {
            DeliveryOption.SAME_DAY -> {
                val slot = cartService.sameDaySlot(cityId)
                slot.date.atTime(slot.window.start).atZone(zone) to slot.date.atTime(slot.window.end).atZone(zone)
            }
            DeliveryOption.EXPRESS -> {
                val start = ZonedDateTime.now(clock.withZone(zone)).truncatedTo(ChronoUnit.MINUTES)
                start to start.plus(EXPRESS_WITHIN)
            }
        }
    }

    private companion object {
        val EXPRESS_WITHIN: Duration = Duration.ofHours(2)
    }
}
