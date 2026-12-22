// Runs the Shopify sync queue: stock pushes (flow 4), fulfilments and delivery events (flow 5) and the
// delivery-rate registration (flow 6). Module: integration-shopify (module 9). Rules: SHP-04, SHP-05.

package com.microstock.shopify.application

import com.microstock.inventory.api.InventoryApi
import com.microstock.orders.api.OrdersApi
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.domain.StockRules
import com.microstock.shopify.domain.SyncRetry
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LocationRow
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.OrderLinkRow
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import com.microstock.shopify.infrastructure.TaskKind
import com.microstock.shopify.infrastructure.TaskRow
import com.microstock.shopify.infrastructure.TaskStatus
import com.microstock.shopify.infrastructure.TrackingState
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Runs due tasks every few seconds (and on demand in tests). */
@Component
class SyncRunner(
    private val sync: JdbcSync,
    private val steps: SyncSteps,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Tries every due task once, each in its own transaction. Returns how many were tried. */
    @Scheduled(fixedDelayString = "\${microstock.shopify.sync-interval:10s}")
    fun runDue(): Int {
        var tried = 0
        do {
            val batch = sync.dueTasks(Instant.now(clock), BATCH)
            batch.forEach { id ->
                runCatching { steps.runOne(id) }.onFailure { log.error("Shopify task {} could not be processed", id, it) }
            }
            tried += batch.size
        } while (batch.size == BATCH)
        return tried
    }

    private companion object {
        const val BATCH = 50
    }
}

/** The transactional step of [SyncRunner]. */
@Component
class SyncSteps(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val accessor: ShopAccessor,
    private val admin: ShopifyAdmin,
    private val inventory: InventoryApi,
    private val orders: OrdersApi,
    private val cities: CityDirectory,
    private val settings: SettingsService,
    private val inbox: ExceptionsInbox,
    private val properties: ShopifyProperties,
    private val clock: Clock,
) {
    /**
     * Runs one task. SHP-05: a task of a disconnected store is dropped, never sent. A failed call is retried
     * after `shopify.syncRetryMinutes` × tries, up to `shopify.syncMaxAttempts`; then it goes to the ops
     * exceptions inbox and the brand's sync errors.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun runOne(id: UUID) {
        val task = sync.lockTask(id)?.takeIf { it.status == TaskStatus.QUEUED } ?: return
        val shop = shops.find(task.shopId)
        val access = shop?.takeIf { it.status == ShopStatus.ACTIVE }?.let(accessor::access)
        if (shop == null || access == null) return sync.finishTask(task.id, TaskStatus.DROPPED, "The store is disconnected")
        try {
            when (task.kind) {
                TaskKind.PUSH_STOCK -> pushStock(shop, access, CityId.parse(task.payload.getValue("cityId")), task.id)
                TaskKind.FULFIL, TaskKind.MARK_DELIVERED, TaskKind.MARK_FAILED -> tracking(shop, access, task)
                TaskKind.SETUP_CARRIER -> setupCarrier(shop, access)
            }
            sync.finishTask(task.id, TaskStatus.DONE, null)
        } catch (failure: ShopifyCallFailed) {
            failed(shop, task, failure)
        }
    }

    // Flow 4 / SHP-04: every mapped variant shows the city's sellable units minus the safety buffer, at the
    // Shopify location that holds the city's stock (created on first push if the brand hasn't chosen one).
    private fun pushStock(
        shop: ShopRow,
        access: ShopAccess,
        cityId: CityId,
        taskId: UUID,
    ) {
        val location = shops.locations(shop.id).firstOrNull { it.cityId == cityId } ?: createLocation(shop, access, cityId)
        val buffer = settings.number(SettingKey.SHOPIFY_STOCK_BUFFER, cityId)
        val levels =
            shops.variants(shop.id).mapNotNull { variant ->
                val sku = variant.skuId ?: return@mapNotNull null
                val item = variant.inventoryItemGid ?: return@mapNotNull null
                StockLevel(item, location.locationGid, StockRules.quantityToPush(inventory.availabilityInCity(sku, cityId), buffer))
            }
        if (levels.isEmpty()) return
        admin.setStock(access, levels, taskId.toString())
        sync.log(shop.id, cityId, LogKind.STOCK_OUT, true, "Stock updated for ${levels.size} variants at ${location.locationName}")
    }

    private fun createLocation(
        shop: ShopRow,
        access: ShopAccess,
        cityId: CityId,
    ): LocationRow {
        val cityName = cities.city(cityId)?.name ?: "City"
        val name = "${properties.carrierName} · $cityName"
        val remote = admin.locations(access).firstOrNull { it.name == name } ?: admin.addLocation(access, name, cityName)
        shops.setLocation(shop.id, cityId, remote.locationGid, remote.name)
        sync.log(shop.id, cityId, LogKind.SETTINGS, true, "Shopify location \"${remote.name}\" now holds the $cityName stock")
        return requireNotNull(shops.locations(shop.id).firstOrNull { it.cityId == cityId })
    }

    // Flow 5: picked up → fulfilled with the tracking link; delivered or failed → a delivery event.
    private fun tracking(
        shop: ShopRow,
        access: ShopAccess,
        task: TaskRow,
    ) {
        val link = sync.linkById(UUID.fromString(task.payload.getValue("linkId"))) ?: return
        val orderId = requireNotNull(link.orderId)
        val facts = orders.orderFacts(orderId) ?: return
        val fulfilment =
            link.fulfillmentGid ?: admin.fulfil(
                access,
                link.shopifyOrderId,
                TrackingInfo(
                    properties.carrierName,
                    facts.orderCode,
                    "${properties.trackingBaseUrl.trimEnd('/')}/t/${facts.trackingToken}",
                ),
            )
        val (state, status, text) =
            when (task.kind) {
                TaskKind.MARK_DELIVERED -> Triple(TrackingState.DELIVERED, "DELIVERED", "delivered")
                TaskKind.MARK_FAILED -> Triple(TrackingState.FAILED, "FAILURE", "delivery failed")
                else -> Triple(TrackingState.FULFILLED, null, "picked up, tracking added")
            }
        status?.let { admin.fulfilmentEvent(access, fulfilment, it) }
        sync.setTracking(link.id, state, fulfilment)
        sync.log(shop.id, link.cityId, LogKind.TRACKING_OUT, true, "Order ${link.shopifyOrderName}: $text", link.shopifyOrderName)
    }

    // Store set-up after linking: the order and uninstall webhooks the app needs (SHP-01/03/05), then flow 6
    // (Shopify asks the app for same-day and express rates at checkout).
    private fun setupCarrier(
        shop: ShopRow,
        access: ShopAccess,
    ) {
        val appUrl = properties.appUrl.trimEnd('/')
        val added = admin.ensureWebhooks(access, "$appUrl/webhooks", STORE_WEBHOOKS)
        if (added.isNotEmpty()) {
            sync.log(shop.id, shop.cityId, LogKind.SETTINGS, true, "Shopify now sends us your orders and app changes")
        }
        val id = admin.registerCarrierService(access, properties.carrierName, "$appUrl/carrier/rates")
        shops.setCarrierService(shop.id, id)
        sync.log(shop.id, shop.cityId, LogKind.SETTINGS, true, "Same-day and express delivery offered at your checkout")
    }

    private fun failed(
        shop: ShopRow,
        task: TaskRow,
        failure: ShopifyCallFailed,
    ) {
        val message = failure.message ?: "Shopify error"
        val cityId = task.cityId ?: shop.cityId
        val delay =
            if (failure.retryable && cityId != null) {
                SyncRetry.delayMinutes(
                    attempts = task.attempts + 1,
                    maxAttempts = settings.number(SettingKey.SHOPIFY_SYNC_MAX_ATTEMPTS, cityId),
                    retryMinutes = settings.number(SettingKey.SHOPIFY_SYNC_RETRY_MINUTES, cityId),
                )
            } else {
                null
            }
        if (delay != null) return sync.retryTask(task.id, message, Instant.now(clock).plus(Duration.ofMinutes(delay)))
        sync.finishTask(task.id, TaskStatus.FAILED, message)
        val what = WHAT[task.kind] ?: "Shopify update"
        sync.log(
            shop.id,
            cityId,
            if (task.kind ==
                TaskKind.PUSH_STOCK
            ) {
                LogKind.STOCK_OUT
            } else {
                LogKind.TRACKING_OUT
            },
            false,
            "$what failed: $message",
        )
        if (cityId != null) raise(shop, task, cityId, what, message)
    }

    private fun raise(
        shop: ShopRow,
        task: TaskRow,
        cityId: CityId,
        what: String,
        message: String,
    ) {
        val link: OrderLinkRow? = task.payload["linkId"]?.let { sync.linkById(UUID.fromString(it)) }
        inbox.raise(
            NewException(
                cityId = cityId,
                kind = ExceptionKind.SHOPIFY_SYNC,
                module = SHOPIFY_MODULE,
                referenceType = "ShopifyTask",
                referenceId = "${shop.id}:${task.kind}:${link?.id ?: ""}",
                orderId = link?.orderId,
                title = "$what failed for ${shop.shopName ?: shop.shopDomain}",
                detail = "$message (after ${task.attempts + 1} tries)",
                dueAt = null,
                suggestedAction = "REVIEW",
                suggestedLabel = "Check the Shopify connection",
                data = mapOf("shop" to shop.shopDomain, "task" to task.id.toString(), "shopifyOrder" to link?.shopifyOrderName),
            ),
        )
    }

    private companion object {
        val WHAT =
            mapOf(
                TaskKind.PUSH_STOCK to "Stock update",
                TaskKind.FULFIL to "Tracking update",
                TaskKind.MARK_DELIVERED to "Delivered update",
                TaskKind.MARK_FAILED to "Failed-delivery update",
                TaskKind.SETUP_CARRIER to "Store set-up (webhooks, checkout delivery options)",
            )

        // Same topics as apps/shopify-app/shopify.app.toml; privacy topics are set in Shopify's Dev Dashboard.
        val STORE_WEBHOOKS = listOf("APP_UNINSTALLED", "ORDERS_CREATE", "ORDERS_PAID", "ORDERS_CANCELLED")
    }
}
