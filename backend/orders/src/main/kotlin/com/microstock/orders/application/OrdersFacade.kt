// Implements the orders module's public API (module 4) for other modules. Rules: ORD-06.

package com.microstock.orders.application

import com.microstock.orders.api.ImportOrderRequest
import com.microstock.orders.api.ImportedOrder
import com.microstock.orders.api.OrderFacts
import com.microstock.orders.api.OrdersApi
import com.microstock.orders.domain.OrderCode
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.shared.api.ids.OrderId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** [OrdersApi] for the other modules. */
@Service
class OrdersFacade(
    private val orders: JdbcOrders,
    private val imports: OrderImportService,
) : OrdersApi {
    override fun importOrder(request: ImportOrderRequest): ImportedOrder = imports.import(request)

    @Transactional(readOnly = true)
    override fun orderFacts(orderId: OrderId): OrderFacts? {
        val order = orders.find(orderId) ?: return null
        val (phone, name) = orders.customerContact(order.customerId)
        return OrderFacts(
            orderId = order.id,
            cityId = order.cityId,
            brandId = order.brandId,
            areaId = order.areaId,
            orderCode = OrderCode.of(order.id),
            customerPhone = phone,
            customerName = name,
            trackingToken = order.trackingToken,
            deliveryOption = order.deliveryOption.name,
            slotDate = order.slotDate,
            windowStart = order.windowStart,
            windowEnd = order.windowEnd,
            total = order.total,
            itemCount = orders.lines(order.id).sumOf { it.quantity },
            status = order.status.name,
            channel = order.channel,
        )
    }
}
