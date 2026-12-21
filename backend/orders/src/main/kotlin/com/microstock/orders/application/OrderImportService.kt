// Fulfil orders from a brand's own shop (Shopify): handover `POST /orders/import`, called in-process by the
// Shopify integration. Module: orders (module 4). Rules: SHP-01 (idempotent), SHP-02 / ORD-06 (customer
// stored against the brand only), SHP-03 (all or nothing), ORD-04, ORD-05, INV-04, DSP-01.

package com.microstock.orders.application

import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.BrandSummary
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuStatus
import com.microstock.catalogue.api.SkuSummary
import com.microstock.dispatch.api.DispatchApi
import com.microstock.dispatch.api.DispatchErrors
import com.microstock.dispatch.api.OrderPlanLine
import com.microstock.dispatch.api.OrderPlanRequest
import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.InventoryErrors
import com.microstock.inventory.api.ReservationLineRequest
import com.microstock.inventory.api.ReservationRequest
import com.microstock.orders.api.ImportOrderRequest
import com.microstock.orders.api.ImportRefusal
import com.microstock.orders.api.ImportedOrder
import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderImportRefused
import com.microstock.orders.api.OrderPaid
import com.microstock.orders.api.OrderPlaced
import com.microstock.orders.api.OrderStatusChanged
import com.microstock.orders.domain.DeliveryOption
import com.microstock.orders.domain.DropKey
import com.microstock.orders.domain.OrderCode
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.infrastructure.AddressRow
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderLineRow
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.AreaSummary
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CustomerId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** Imports shop orders as paid Fulfil orders. */
@Service
class OrderImportService(
    private val orders: JdbcOrders,
    private val catalogue: CatalogueApi,
    private val inventory: InventoryApi,
    private val dispatch: DispatchApi,
    private val settings: SettingsService,
    private val areas: AreaLocator,
    private val slots: DeliverySlots,
    private val outbox: EventOutbox,
    private val clock: Clock,
) {
    private val random = SecureRandom()

    /**
     * Imports [request]. Everything happens in one transaction, so a refusal at any step (even after
     * dispatch has started planning) leaves nothing behind (SHP-03).
     *
     * @throws OrderImportRefused when the order can't be served
     */
    @Transactional
    fun import(request: ImportOrderRequest): ImportedOrder {
        orders.findByExternalRef(request.brandId, request.externalRef)?.let {
            return ImportedOrder(it.id, OrderCode.of(it.id), it.trackingToken, created = false)
        }
        val checked = check(request)
        // ORD-06 / SHP-02: the shop's customer is stored against this brand only.
        val customer =
            orders.findOrCreateExternalCustomer(
                checked.brand.id,
                request.cityId,
                request.customerRef,
                request.customerPhone,
                request.customerName,
            )
        val address =
            AddressRow(
                UUID.randomUUID(),
                request.flat.trim().ifBlank { "-" },
                request.building.trim().ifBlank { "-" },
                request.landmark?.trim()?.ifBlank { null },
                request.location.latitude,
                request.location.longitude,
                checked.area.id,
            )
        orders.insertAddress(customer, address)
        val lines =
            request.lines.zip(checked.skus).map { (line, sku) ->
                OrderLineRow(sku.id, sku.name, sku.packSize, line.unitPrice, line.quantity)
            }
        val order = newOrder(request, checked, customer.id, address.id, lines)
        orders.insert(order, lines)
        holdStock(planRequest(order, checked.brand.displayName, address, checked.area.name, lines))

        // The shop already took the payment, so the order is paid as soon as it is placed.
        outbox.append(ORDERS_MODULE, OrderPlaced(order.id, order.brandId, order.total.paise, order.cityId))
        orders.updateStatus(order, OrderStatus.PAID, "Paid on the brand's shop (${request.sourceLabel})")
        outbox.append(
            ORDERS_MODULE,
            OrderStatusChanged(order.id, order.brandId, OrderStatus.PLACED.name, OrderStatus.PAID.name, order.cityId),
        )
        outbox.append(ORDERS_MODULE, OrderPaid(order.id, order.brandId, order.cityId))
        return ImportedOrder(order.id, OrderCode.of(order.id), order.trackingToken, created = true)
    }

    private data class Checked(
        val brand: BrandSummary,
        val skus: List<SkuSummary>,
        val area: AreaSummary,
        val option: DeliveryOption,
    )

    // SHP-03: every refusal happens before anything is written (stock is the last check, inside holdStock).
    private fun check(request: ImportOrderRequest): Checked {
        val brand = catalogue.brand(request.brandId)
        if (brand == null || brand.status != BrandStatus.VERIFIED || brand.plan != BrandPlan.FULFIL) {
            throw OrderImportRefused(ImportRefusal.BRAND_NOT_ACTIVE)
        }
        require(request.lines.isNotEmpty() && request.lines.all { it.quantity > 0 && it.unitPrice.paise > 0 }) {
            "An imported order needs at least one priced line"
        }
        val skus =
            request.lines.map { line ->
                catalogue.sku(line.skuId)?.takeIf { it.brandId == brand.id && it.status == SkuStatus.ACTIVE }
                    ?: throw OrderImportRefused(ImportRefusal.UNKNOWN_ITEM)
            }
        // ORD-04: only addresses inside an open area are served.
        val area =
            areas.areaContaining(request.cityId, request.location)?.takeIf { it.status == "OPEN" }
                ?: throw OrderImportRefused(ImportRefusal.OUTSIDE_AREA)
        return Checked(brand, skus, area, DeliveryOption.valueOf(request.deliveryOption))
    }

    private fun newOrder(
        request: ImportOrderRequest,
        checked: Checked,
        customerId: CustomerId,
        addressId: UUID,
        lines: List<OrderLineRow>,
    ): OrderRow {
        val items = lines.fold(Money.ZERO) { sum, line -> sum + line.total }
        val (start, end) = slots.slot(request.cityId, checked.option)
        return OrderRow(
            id = OrderId.new(),
            cityId = request.cityId,
            brandId = checked.brand.id,
            cartId = null,
            customerId = customerId,
            addressId = addressId,
            areaId = checked.area.id,
            deliveryOption = checked.option,
            slotDate = start.toLocalDate(),
            windowStart = start.toLocalTime(),
            windowEnd = end.toLocalTime(),
            status = OrderStatus.PLACED,
            items = items,
            // The customer paid the brand on its own shop; the network charges its fees to the brand.
            customerDeliveryFee = Money.ZERO,
            brandDeliveryFee = brandDeliveryFee(request, checked.option),
            expressFee = Money.ZERO,
            total = items,
            appliedSettings = settings.snapshot(APPLIED_SETTINGS, request.cityId),
            deliveryFeePolicy = "BRAND_SHOP",
            trackingToken = newToken(),
            instructions = request.instructions?.trim()?.ifBlank { null },
            placedAt = Instant.now(clock),
            channel = CHANNEL,
            externalRef = request.externalRef,
        )
    }

    // DSP-05: the drop key lets dispatch group this order with any other order to the same door.
    private fun planRequest(
        order: OrderRow,
        brandName: String,
        address: AddressRow,
        areaName: String,
        lines: List<OrderLineRow>,
    ) = OrderPlanRequest(
        orderId = order.id,
        cityId = order.cityId,
        brandId = order.brandId,
        brandName = brandName,
        channel = CHANNEL,
        orderCode = OrderCode.of(order.id),
        orderValuePaise = order.total.paise,
        areaId = order.areaId,
        location = GeoPoint(address.latitude, address.longitude),
        dropKey = DropKey.of(address.flat, address.building, address.latitude, address.longitude),
        dropLabel = "${address.building} · $areaName",
        expressDelivery = order.deliveryOption == DeliveryOption.EXPRESS,
        slotDate = order.slotDate,
        windowStart = order.windowStart,
        windowEnd = order.windowEnd,
        instructions = order.instructions,
        lines = lines.map { OrderPlanLine(it.skuId, it.name, it.packSize, it.quantity) },
    )

    // DSP-01 / DSP-02 and INV-04: dispatch picks the stockist(s) and each part's stock is held there.
    private fun holdStock(request: OrderPlanRequest) {
        try {
            dispatch.planOrder(request).parts.forEach { part ->
                inventory.reserve(
                    ReservationRequest(
                        request.orderId,
                        part.stockistId,
                        part.lines.map { (sku, qty) ->
                            ReservationLineRequest(sku, qty)
                        },
                    ),
                )
            }
        } catch (e: DomainException) {
            if (e.code == DispatchErrors.NO_STOCKIST || e.code == InventoryErrors.INSUFFICIENT_STOCK) {
                throw OrderImportRefused(ImportRefusal.NO_STOCK)
            }
            throw e
        }
    }

    // The brand pays the network's delivery fee for every Fulfil order, plus the express fee when chosen.
    private fun brandDeliveryFee(
        request: ImportOrderRequest,
        option: DeliveryOption,
    ): Money {
        val base = settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, request.cityId)
        return if (option == DeliveryOption.EXPRESS) base + settings.money(SettingKey.DELIVERY_EXPRESS_FEE, request.cityId) else base
    }

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private companion object {
        const val CHANNEL = "FULFIL"
        const val TOKEN_BYTES = 18

        // ORD-05: the settings that priced the order, stored on it.
        val APPLIED_SETTINGS =
            listOf(
                SettingKey.PLAN_FULFIL_COMMISSION_PCT,
                SettingKey.PLAN_FULFIL_FULFILMENT_FEE,
                SettingKey.FEES_DELIVERY_PER_ORDER,
                SettingKey.DELIVERY_EXPRESS_FEE,
                SettingKey.DELIVERY_SAME_DAY_WINDOW,
                SettingKey.RESERVATION_HOLD_MINUTES,
                SettingKey.DISPATCH_PLAN_LEAD_MINUTES,
                SettingKey.SHOPIFY_STOCK_BUFFER,
            )
    }
}
