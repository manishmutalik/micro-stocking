// What payments needs from orders to bill brands (a port orders implements, because orders already
// depends on payments), and the events billing publishes. Module: payments (module 7).
// Rules: PAY-02, PAY-04, PAY-05, ORD-05.

package com.microstock.payments.api

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import java.time.Instant

/** Implemented by the orders module: the money of delivered orders. */
interface OrderBillingSource {
    /** The billing facts of [orderId], or null if it doesn't exist or was never delivered. */
    fun deliveredOrder(orderId: OrderId): DeliveredOrder?

    /** Orders of [brandId] delivered from [from] (inclusive) to [until] (exclusive), oldest first. */
    fun deliveredOrders(
        brandId: BrandId,
        from: Instant,
        until: Instant,
    ): List<DeliveredOrder>
}

/**
 * The money of one delivered order, frozen when it was placed (ORD-05).
 *
 * @property customerDelivery delivery and express fees the customer paid on top of [items]
 * @property deliveryCharge the network's whole delivery fee for the order, whoever pays it (CAT-04)
 * @property commission the plan's commission rate stored on the order
 * @property orderFee the plan's pick or fulfilment fee stored on the order
 */
data class DeliveredOrder(
    val orderId: OrderId,
    val cityId: CityId,
    val brandId: BrandId,
    val orderCode: String,
    val deliveredAt: Instant,
    val items: Money,
    val customerDelivery: Money,
    val deliveryCharge: Money,
    val commission: BasisPoints,
    val orderFee: Money,
)

/**
 * PAY-04: a brand's weekly statement is ready.
 *
 * @property period as shown to people, e.g. `15–21 Dec 2026`
 * @property totalPaise what the network pays the brand, or what the brand owes when it is an invoice
 */
data class StatementIssued(
    val brandId: BrandId,
    val period: String,
    val totalPaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "StatementIssued"
    override val aggregateType = "Brand"
    override val aggregateId get() = brandId.toString()
}

/** PAY-05: a stockist's month was paid. [period] is shown to people, e.g. `Dec 2026`. */
data class PayoutSent(
    val stockistId: StockistId,
    val period: String,
    val amountPaise: Long,
    override val cityId: CityId,
) : DomainEvent {
    override val eventType = "PayoutSent"
    override val aggregateType = "Stockist"
    override val aggregateId get() = stockistId.toString()
}
