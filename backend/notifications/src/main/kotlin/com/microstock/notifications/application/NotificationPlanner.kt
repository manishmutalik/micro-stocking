// Decides who to tell about each event, and with which message (the handover's notifications table).
// Module: notifications (module 8). Rules: NTF-01 (customer messages in the brand's name), NTF-03
// (recipient's language), NTF-04 (only queues; never sends or throws into the order flow).

package com.microstock.notifications.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.dispatch.api.DispatchApi
import com.microstock.notifications.NotificationsProperties
import com.microstock.orders.api.OrderFacts
import com.microstock.orders.api.OrdersApi
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Reacts to the events in the handover's notifications table by queueing one message per recipient.
 *
 * | Event | Customer | Brand | Stockist | Ops |
 * | --- | --- | --- | --- | --- |
 * | `OrderPaid` | confirmation | new order | | |
 * | `StockistAssigned` | | | pick request | |
 * | `DeliveryStatusChanged` (picked up / out for delivery) | tracking link | | | |
 * | `DeliveryFailed` | what next | notice | | email |
 * | `LowStock` | | restock alert | | rebalance hint |
 * | `BatchNearExpiry` | | pull-back alert | set aside | email |
 * | `AssignmentFailed` | delay notice | | | email |
 * | `PackDeadlineMissed` | | | reminder | |
 * | `StatementIssued`, `PayoutSent` (build step 8) | | statement | earnings | |
 */
@Component
class NotificationPlanner(
    private val queue: NotificationQueue,
    private val recipients: RecipientDirectory,
    private val orders: OrdersApi,
    private val catalogue: CatalogueApi,
    private val dispatch: DispatchApi,
    private val areas: AreaLocator,
    private val cities: CityDirectory,
    private val properties: NotificationsProperties,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    override val consumerName = "notifications.messages"

    override val eventTypes =
        setOf(
            "OrderPaid",
            "StockistAssigned",
            "DeliveryStatusChanged",
            "DeliveryFailed",
            "LowStock",
            "BatchNearExpiry",
            "AssignmentFailed",
            "PackDeadlineMissed",
            "StatementIssued",
            "PayoutSent",
        )

    // NTF-04: whatever goes wrong while planning is logged and swallowed, so the relay never holds back
    // the other modules' handlers for a message.
    @Suppress("TooGenericExceptionCaught")
    override fun handle(event: PublishedEvent) {
        try {
            val json = objectMapper.readTree(event.payloadJson)
            val ref = EventRef(event.id.value, event.eventType)
            plan(event, json).forEach { queue.enqueue(it, ref) }
        } catch (e: RuntimeException) {
            log.error("Could not plan messages for {} {}", event.eventType, event.id, e)
        }
    }

    /** The messages [event] calls for. */
    fun plan(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> =
        when (event.eventType) {
            "OrderPaid" -> orderPaid(json)
            "StockistAssigned" -> stockistAssigned(event, json)
            "DeliveryStatusChanged" -> outForDelivery(json)
            "DeliveryFailed" -> deliveryFailed(event, json)
            "LowStock" -> lowStock(event, json)
            "BatchNearExpiry" -> batchNearExpiry(event, json)
            "AssignmentFailed" -> assignmentFailed(event, json)
            "PackDeadlineMissed" -> packDeadlineMissed(event, json)
            "StatementIssued" -> statementIssued(event, json)
            "PayoutSent" -> payoutSent(event, json)
            else -> emptyList()
        }

    private fun orderPaid(json: JsonNode): List<PlannedMessage> {
        val order = order(json) ?: return emptyList()
        val brand = brandName(order.brandId)
        val values = orderValues(order, brand)
        val customer = customerMessage("order_paid.customer", order, brand, values)
        val team =
            recipients.brandTeam(order.brandId).map {
                PlannedMessage(
                    "order_paid.brand",
                    it,
                    values,
                    order.cityId,
                    order.orderId,
                    order.brandId,
                    brand,
                    "order_paid.brand:${order.orderId}:${it.id}",
                )
            }
        return listOf(customer) + team
    }

    private fun stockistAssigned(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val order = order(json) ?: return emptyList()
        val brand = brandName(order.brandId)
        val parts = dispatch.partsForOrder(order.orderId)
        val zone = zone(order.cityId)
        return ids(json, "stockistIds").map(StockistId::parse).distinct().mapNotNull { stockistId ->
            val part = parts.firstOrNull { it.stockistId == stockistId } ?: return@mapNotNull null
            val stockist = recipients.stockist(stockistId) ?: return@mapNotNull null
            val values =
                mapOf(
                    "orderCode" to order.orderCode,
                    "units" to part.units.toString(),
                    "packBy" to time(part.packDeadline, zone),
                    "brandName" to brand,
                )
            PlannedMessage(
                "stockist_assigned.stockist",
                stockist,
                values,
                order.cityId,
                order.orderId,
                order.brandId,
                brand,
                "stockist_assigned:${event.id}:$stockistId",
            )
        }
    }

    // The handover says "out for delivery"; manual carriers jump straight to picked up, so the first of
    // the two sends the message and the dedupe key stops a second one.
    private fun outForDelivery(json: JsonNode): List<PlannedMessage> {
        if (json["status"]?.asString() !in setOf("PICKED_UP", "OUT_FOR_DELIVERY")) return emptyList()
        val trip = json["tripId"]?.asString()
        return ids(json, "orderIds").map(OrderId::parse).mapNotNull(orders::orderFacts).map { order ->
            val brand = brandName(order.brandId)
            customerMessage("out_for_delivery.customer", order, brand, orderValues(order, brand), trip)
        }
    }

    private fun deliveryFailed(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val order = order(json) ?: return emptyList()
        val brand = brandName(order.brandId)
        val values =
            orderValues(order, brand) +
                mapOf(
                    "cause" to words(json["cause"]?.asString()),
                    "payer" to words(json["payer"]?.asString()),
                    "opsUrl" to "${properties.links.opsConsole}/exceptions",
                )
        return listOf(customerMessage("delivery_failed.customer", order, brand, values, json["tripId"]?.asString())) +
            brandMessages("delivery_failed.brand", order.brandId, order.cityId, values, event, order.orderId) +
            opsMessages("delivery_failed.ops", order.cityId, values, event, order.orderId, order.brandId)
    }

    private fun lowStock(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val brandId = BrandId.parse(json.text("brandId"))
        val cityId = event.cityId
        val values =
            mapOf(
                "brandName" to brandName(brandId),
                "skuName" to (catalogue.sku(SkuId.parse(json.text("skuId")))?.name ?: "A product"),
                "units" to json.text("sellableUnits"),
                "threshold" to json.text("threshold"),
                "areaName" to (areas.area(AreaId.parse(json.text("areaId")))?.name ?: "your area"),
                "portalUrl" to "${properties.links.brandPortal}/stock",
                "opsUrl" to "${properties.links.opsConsole}/dispatch",
            )
        return brandMessages("low_stock.brand", brandId, cityId, values, event) +
            opsMessages("low_stock.ops", cityId, values, event, null, brandId)
    }

    private fun batchNearExpiry(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val brandId = BrandId.parse(json.text("brandId"))
        val stockistId = StockistId.parse(json.text("stockistId"))
        val values =
            mapOf(
                "brandName" to brandName(brandId),
                "skuName" to (catalogue.sku(SkuId.parse(json.text("skuId")))?.name ?: "A product"),
                "batchNumber" to json.text("batchNumber"),
                "units" to json.text("units"),
                "expiryDate" to LocalDate.parse(json.text("expiryDate")).format(DATE),
                "stockistName" to recipients.stockistName(stockistId),
                "portalUrl" to "${properties.links.brandPortal}/stock",
                "opsUrl" to properties.links.opsConsole,
            )
        val stockist =
            recipients.stockist(stockistId)?.let {
                PlannedMessage(
                    "batch_near_expiry.stockist",
                    it,
                    values,
                    event.cityId,
                    brandId = brandId,
                    dedupeKey = "batch_near_expiry.stockist:${event.id}",
                )
            }
        return brandMessages("batch_near_expiry.brand", brandId, event.cityId, values, event) +
            listOfNotNull(stockist) +
            opsMessages("batch_near_expiry.ops", event.cityId, values, event, null, brandId)
    }

    // "Delay notice if needed": once per order, however many parts fail.
    private fun assignmentFailed(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val order = order(json) ?: return emptyList()
        val brand = brandName(order.brandId)
        val values =
            orderValues(order, brand) + mapOf("reason" to json.text("reason"), "opsUrl" to "${properties.links.opsConsole}/exceptions")
        return listOf(customerMessage("assignment_failed.customer", order, brand, values)) +
            opsMessages("assignment_failed.ops", order.cityId, values, event, order.orderId, order.brandId)
    }

    private fun packDeadlineMissed(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val order = order(json) ?: return emptyList()
        val stockist = recipients.stockist(StockistId.parse(json.text("stockistId"))) ?: return emptyList()
        val values = mapOf("orderCode" to order.orderCode, "packBy" to time(Instant.parse(json.text("packDeadline")), zone(order.cityId)))
        return listOf(
            PlannedMessage(
                "pack_deadline_missed.stockist",
                stockist,
                values,
                order.cityId,
                order.orderId,
                order.brandId,
                null,
                "pack_deadline_missed:${event.id}",
            ),
        )
    }

    // Build step 8 publishes these; the payload contract is in the module README.
    private fun statementIssued(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val brandId = BrandId.parse(json.text("brandId"))
        val values =
            mapOf(
                "period" to json.text("period"),
                "amount" to money(json, "totalPaise"),
                "portalUrl" to properties.links.brandPortal,
            )
        return brandMessages("statement_issued.brand", brandId, event.cityId, values, event)
    }

    private fun payoutSent(
        event: PublishedEvent,
        json: JsonNode,
    ): List<PlannedMessage> {
        val stockist = recipients.stockist(StockistId.parse(json.text("stockistId"))) ?: return emptyList()
        val values = mapOf("period" to json.text("period"), "amount" to money(json, "amountPaise"))
        return listOf(PlannedMessage("payout_sent.stockist", stockist, values, event.cityId, dedupeKey = "payout_sent:${event.id}"))
    }

    // NTF-01: customer messages carry the brand's name. One per order and message ([scope] narrows it, e.g.
    // to a trip, so a second delivery attempt is told again). ORD-06: only this brand's customer.
    private fun customerMessage(
        key: String,
        order: OrderFacts,
        brand: String,
        values: Map<String, String>,
        scope: String? = null,
    ) = PlannedMessage(
        key,
        recipients.customer(order),
        values,
        order.cityId,
        order.orderId,
        order.brandId,
        brand,
        listOfNotNull(key, order.orderId.toString(), scope).joinToString(":"),
    )

    @Suppress("LongParameterList")
    private fun brandMessages(
        key: String,
        brandId: BrandId,
        cityId: CityId?,
        values: Map<String, String>,
        event: PublishedEvent,
        orderId: OrderId? = null,
    ) = recipients.brandTeam(brandId).map { PlannedMessage(key, it, values, cityId, orderId, brandId, null, "$key:${event.id}:${it.id}") }

    @Suppress("LongParameterList")
    private fun opsMessages(
        key: String,
        cityId: CityId?,
        values: Map<String, String>,
        event: PublishedEvent,
        orderId: OrderId?,
        brandId: BrandId?,
    ) = recipients.ops(cityId).map { PlannedMessage(key, it, values, cityId, orderId, brandId, null, "$key:${event.id}:${it.id}") }

    private fun orderValues(
        order: OrderFacts,
        brand: String,
    ): Map<String, String> =
        mapOf(
            "brandName" to brand,
            "orderCode" to order.orderCode,
            "total" to order.total.toDisplayString(),
            "itemCount" to order.itemCount.toString(),
            "slotLabel" to "${order.slotDate.format(DATE)}, ${order.windowStart.format(CLOCK)}–${order.windowEnd.format(CLOCK)}",
            "trackingUrl" to "${properties.links.storefront}/t/${order.trackingToken}",
            "portalUrl" to properties.links.brandPortal,
        )

    private fun order(json: JsonNode): OrderFacts? = json["orderId"]?.asString()?.let { orders.orderFacts(OrderId.parse(it)) }

    private fun brandName(id: BrandId): String = catalogue.brand(id)?.displayName ?: "Your order"

    private fun zone(cityId: CityId): ZoneId = cities.city(cityId)?.timezone ?: ZoneId.of("Asia/Kolkata")

    private fun time(
        at: Instant,
        zone: ZoneId,
    ): String = at.atZone(zone).format(DATE_TIME)

    private fun ids(
        json: JsonNode,
        field: String,
    ): List<String> = json[field]?.values()?.map { it.asString() }.orEmpty()

    private fun money(
        json: JsonNode,
        field: String,
    ): String = Money(json[field]?.asLong() ?: 0).toDisplayString()

    // `CUSTOMER_UNAVAILABLE` → "customer unavailable".
    private fun words(code: String?): String = code?.lowercase()?.replace('_', ' ') ?: "unknown"

    private fun JsonNode.text(field: String): String = requireNotNull(this[field]?.asString()) { "Event has no $field" }

    private companion object {
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
    }
}
