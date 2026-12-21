// Public interface of the orders module (module 4) for other modules. Notifications reads the facts
// it needs to tell a customer about their order. Rules: ORD-06 (a customer belongs to one brand).

package com.microstock.orders.api

import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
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
}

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
)
