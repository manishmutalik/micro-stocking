// Flow 3 (orders in): a paid Shopify order the network can serve becomes a Fulfil order; any other order is
// left for the brand's own shipping, with the reason recorded. Module: integration-shopify (module 9).
// Rules: SHP-01 (once per order), SHP-02 / ORD-06 (customer stored against the brand only), SHP-03.

package com.microstock.shopify.application

import com.microstock.orders.api.ImportOrderLine
import com.microstock.orders.api.ImportOrderRequest
import com.microstock.orders.api.ImportRefusal
import com.microstock.orders.api.ImportedOrder
import com.microstock.orders.api.OrderImportRefused
import com.microstock.orders.api.OrdersApi
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import com.microstock.shopify.domain.OrderScreening
import com.microstock.shopify.domain.Screening
import com.microstock.shopify.domain.ShopifyOrder
import com.microstock.shopify.domain.SkipReason
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LinkStatus
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/** What the intake did with one Shopify order. */
data class IntakeOutcome(
    val status: String,
    val orderId: String?,
    val reason: String?,
)

/** Decides and records each Shopify order's fate. */
@Service
class OrderIntake(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val importer: OrderImporter,
    private val inbox: ExceptionsInbox,
) {
    /**
     * Handles an `orders/create` or `orders/paid` webhook. An order already imported is never imported again;
     * an order left only because it wasn't paid yet is looked at again when it is paid. Joins the webhook's
     * transaction; the import itself runs in its own (SHP-03), so a refusal leaves nothing half-saved.
     */
    @Suppress("ReturnCount")
    fun received(
        shop: ShopRow,
        order: ShopifyOrder,
    ): IntakeOutcome {
        val existing = sync.findLink(shop.id, order.id)
        if (existing != null) {
            val retry = existing.status == LinkStatus.LEFT_TO_BRAND && existing.reasonCode == SkipReason.NOT_PAID.name
            if (!retry) return IntakeOutcome(existing.status.name, existing.orderId?.toString(), existing.reason)
        }
        if (shop.status != ShopStatus.ACTIVE || shop.brandId == null || shop.cityId == null) {
            return left(shop, order, null, "The store isn't connected to a brand")
        }
        val skuByVariant = shops.skuMap(shop.id).mapKeys { it.key.substringAfterLast('/') }.mapValues { it.value.value }
        return when (val screening = OrderScreening.screen(order, skuByVariant)) {
            is Screening.Skip -> left(shop, order, screening.reason, screening.reason.label + (screening.detail?.let { ": $it" } ?: ""))
            is Screening.Accept -> import(shop, order, screening)
        }
    }

    /** `orders/cancelled`: an imported order is cancelled by ops (the network may already be packing it). */
    fun cancelled(
        shop: ShopRow,
        order: ShopifyOrder,
    ) {
        val link = sync.findLink(shop.id, order.id) ?: return
        if (link.cancelledOnShop) return
        sync.markCancelledOnShop(link.id)
        val orderId = link.orderId ?: return
        sync.log(
            shop.id,
            shop.cityId,
            LogKind.ORDER_IN,
            false,
            "Order ${order.name} was cancelled on Shopify after it was sent to us",
            order.name,
        )
        inbox.raise(
            NewException(
                cityId = requireNotNull(shop.cityId ?: link.cityId),
                kind = ExceptionKind.SHOPIFY_SYNC,
                module = SHOPIFY_MODULE,
                referenceType = "ShopifyOrder",
                referenceId = link.id.toString(),
                orderId = orderId,
                title = "Cancelled on Shopify: ${order.name}",
                detail = "${shop.shopName ?: shop.shopDomain} cancelled this order on Shopify. Cancel it here before it is picked up.",
                dueAt = null,
                suggestedAction = "REVIEW",
                suggestedLabel = "Cancel the order",
                data = mapOf("shop" to shop.shopDomain, "shopifyOrder" to order.name),
            ),
        )
    }

    private fun import(
        shop: ShopRow,
        order: ShopifyOrder,
        accepted: Screening.Accept,
    ): IntakeOutcome {
        val address = requireNotNull(order.shippingAddress)
        val request =
            ImportOrderRequest(
                brandId = requireNotNull(shop.brandId),
                cityId = requireNotNull(shop.cityId),
                externalRef = "shopify:${shop.shopDomain}:${order.id}",
                // SHP-02: the shop's customer, known only to this brand; guest orders are keyed by phone.
                customerRef = "shopify:${shop.shopDomain}:" + (order.customerId?.let { "customer:$it" } ?: "phone:${accepted.phone}"),
                customerPhone = accepted.phone,
                customerName = address.name,
                flat = address.address2.orEmpty(),
                building = listOfNotNull(address.address1, address.zip).joinToString(", "),
                landmark = null,
                location = GeoPoint(accepted.latitude, accepted.longitude),
                deliveryOption = if (accepted.express) "EXPRESS" else "SAME_DAY",
                instructions = order.note,
                sourceLabel = "Shopify order ${order.name}",
                lines = accepted.lines.map { ImportOrderLine(SkuId(it.skuId), it.quantity, Money(it.unitPricePaise)) },
            )
        val imported: ImportedOrder =
            try {
                importer.import(request)
            } catch (refused: OrderImportRefused) {
                return left(shop, order, refused.refusal.toSkipReason(), refused.refusal.label)
            }
        sync.saveLink(shop.id, shop.cityId, order.id, order.name, imported.orderId, LinkStatus.IMPORTED, null, null)
        sync.log(shop.id, shop.cityId, LogKind.ORDER_IN, true, "Order ${order.name} is ours to deliver: ${imported.orderCode}", order.name)
        return IntakeOutcome(LinkStatus.IMPORTED.name, imported.orderId.toString(), null)
    }

    private fun left(
        shop: ShopRow,
        order: ShopifyOrder,
        reason: SkipReason?,
        text: String,
    ): IntakeOutcome {
        sync.saveLink(shop.id, shop.cityId, order.id, order.name, null, LinkStatus.LEFT_TO_BRAND, reason?.name, text)
        // Reasons the brand can fix (matching, phone, map pin) count as sync errors; the rest are information.
        sync.log(
            shop.id,
            shop.cityId,
            LogKind.ORDER_IN,
            reason !in FIXABLE,
            "Order ${order.name} left for your own shipping: $text",
            order.name,
        )
        return IntakeOutcome(LinkStatus.LEFT_TO_BRAND.name, null, text)
    }

    private fun ImportRefusal.toSkipReason() =
        when (this) {
            ImportRefusal.BRAND_NOT_ACTIVE -> SkipReason.BRAND_NOT_ACTIVE
            ImportRefusal.OUTSIDE_AREA -> SkipReason.OUTSIDE_AREA
            ImportRefusal.UNKNOWN_ITEM -> SkipReason.UNKNOWN_ITEM
            ImportRefusal.NO_STOCK -> SkipReason.NO_STOCK
        }

    private companion object {
        val FIXABLE = setOf(SkipReason.UNMAPPED_ITEM, SkipReason.BAD_PRICE, SkipReason.NO_PHONE, SkipReason.UNKNOWN_ITEM)
    }
}

/** Runs one import in its own transaction, so a refused import rolls back alone (SHP-03). */
@Component
class OrderImporter(
    private val orders: OrdersApi,
) {
    /** @throws OrderImportRefused when the order can't be served */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun import(request: ImportOrderRequest): ImportedOrder = orders.importOrder(request)
}

/** Name of this module in the exceptions inbox and the outbox. */
const val SHOPIFY_MODULE = "shopify"
