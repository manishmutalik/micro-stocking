// Queues writes to Shopify (stock and tracking) so they are retried and never hold back the order flow.
// Module: integration-shopify (module 9). Rules: SHP-04, SHP-05; flow 4 (debounced stock pushes).

package com.microstock.shopify.application

import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import com.microstock.shopify.infrastructure.TaskKind
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Adds tasks to the Shopify sync queue. Joins the caller's transaction. */
@Component
class SyncQueue(
    private val sync: JdbcSync,
    private val settings: SettingsService,
    private val clock: Clock,
) {
    /** Queues [kind] for [shop] unless a queued task with [dedupeKey] already covers it. SHP-05: never for a disconnected shop. */
    fun enqueue(
        shop: ShopRow,
        kind: TaskKind,
        dedupeKey: String,
        payload: Map<String, String>,
        dueAt: Instant,
    ): Boolean {
        if (shop.status != ShopStatus.ACTIVE) return false
        return sync.enqueue(shop.id, shop.cityId, kind, dedupeKey, payload, dueAt)
    }

    /** Queues one stock push for [shop] in [cityId], due at [dueAt]; a queued push absorbs it. */
    fun enqueueStockPush(
        shop: ShopRow,
        cityId: CityId,
        dueAt: Instant,
    ): Boolean = enqueue(shop, TaskKind.PUSH_STOCK, "stock:${shop.id}:$cityId", mapOf("cityId" to cityId.toString()), dueAt)

    /**
     * Flow 4: stock changed in [cityId]. Every change within `shopify.stockSyncDelayMinutes` is covered
     * by one push, so a busy packing hour doesn't flood the store with updates.
     */
    fun stockChanged(
        shop: ShopRow,
        cityId: CityId,
    ): Boolean {
        val delay = settings.number(SettingKey.SHOPIFY_STOCK_SYNC_DELAY_MINUTES, cityId).toLong()
        return enqueueStockPush(shop, cityId, Instant.now(clock).plus(Duration.ofMinutes(delay)))
    }
}
