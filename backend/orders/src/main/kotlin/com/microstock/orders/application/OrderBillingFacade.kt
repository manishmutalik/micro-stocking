// Gives payments the money of delivered orders, at the rates stored on each order. Module: orders (module 4).
// Rules: ORD-05 (stored rates), PAY-02, CAT-04.

package com.microstock.orders.application

import com.microstock.orders.domain.OrderCode
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.payments.api.DeliveredOrder
import com.microstock.payments.api.OrderBillingSource
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/** [OrderBillingSource] over the orders tables. */
@Service
@Transactional(readOnly = true)
class OrderBillingFacade(
    private val orders: JdbcOrders,
) : OrderBillingSource {
    override fun deliveredOrder(orderId: OrderId): DeliveredOrder? {
        val order = orders.find(orderId) ?: return null
        return orders.deliveredAt(orderId)?.let { billing(order, it) }
    }

    override fun deliveredOrders(
        brandId: BrandId,
        from: Instant,
        until: Instant,
    ): List<DeliveredOrder> = orders.deliveredBetween(brandId, from, until).map { (order, at) -> billing(order, at) }

    // The channel decides which plan's rates apply, so an order placed before a plan change (CAT-05) keeps its own.
    private fun billing(
        order: OrderRow,
        deliveredAt: Instant,
    ): DeliveredOrder {
        val storefront = order.channel == "STOREFRONT"
        val commission = if (storefront) SettingKey.PLAN_STOREFRONT_COMMISSION_PCT else SettingKey.PLAN_FULFIL_COMMISSION_PCT
        val orderFee = if (storefront) SettingKey.PLAN_STOREFRONT_PICK_FEE else SettingKey.PLAN_FULFIL_FULFILMENT_FEE
        return DeliveredOrder(
            order.id,
            order.cityId,
            order.brandId,
            OrderCode.of(order.id),
            deliveredAt,
            items = order.items,
            customerDelivery = order.customerDeliveryFee + order.expressFee,
            deliveryCharge = order.customerDeliveryFee + order.brandDeliveryFee + order.expressFee,
            commission = BasisPoints(stored(order, commission).toInt()),
            orderFee = Money(stored(order, orderFee)),
        )
    }

    private fun stored(
        order: OrderRow,
        key: SettingKey,
    ): Long = requireNotNull(order.appliedSettings[key.key]) { "ORD-05: order ${order.id} has no stored ${key.key}" }.toLong()
}
