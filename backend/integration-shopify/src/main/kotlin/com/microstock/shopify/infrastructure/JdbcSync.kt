// Order links, received webhooks, the outgoing sync queue and the sync log.
// Module: integration-shopify (module 9). Rules: SHP-01 (once per webhook ID), SHP-03, SHP-05.

package com.microstock.shopify.infrastructure

import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** What happened to a Shopify order. */
enum class LinkStatus { IMPORTED, LEFT_TO_BRAND }

/** Tracking written back to Shopify so far (flow 5). */
enum class TrackingState { NONE, FULFILLED, DELIVERED, FAILED }

/** One Shopify order and its fate. */
data class OrderLinkRow(
    val id: UUID,
    val cityId: CityId?,
    val shopId: UUID,
    val shopifyOrderId: String,
    val shopifyOrderName: String,
    val orderId: OrderId?,
    val status: LinkStatus,
    val reasonCode: String?,
    val reason: String?,
    val fulfillmentGid: String?,
    val trackingState: TrackingState,
    val cancelledOnShop: Boolean,
    val createdAt: Instant,
)

/** Kinds of writes to Shopify. */
enum class TaskKind { PUSH_STOCK, FULFIL, MARK_DELIVERED, MARK_FAILED, SETUP_CARRIER }

/** Queue status. `DROPPED`: the shop was disconnected before the task ran (SHP-05). */
enum class TaskStatus { QUEUED, DONE, FAILED, DROPPED }

/** One queued write. */
data class TaskRow(
    val id: UUID,
    val cityId: CityId?,
    val shopId: UUID,
    val kind: TaskKind,
    val payload: Map<String, String>,
    val status: TaskStatus,
    val attempts: Int,
)

/** Sync log kinds. */
enum class LogKind { INSTALL, LINK, PRODUCTS, ORDER_IN, STOCK_OUT, TRACKING_OUT, UNINSTALL, PRIVACY, SETTINGS }

/** One sync log line. */
data class LogRow(
    val kind: LogKind,
    val ok: Boolean,
    val message: String,
    val reference: String?,
    val at: Instant,
)

/** The sync tables. */
@Repository
@Suppress("TooManyFunctions") // one repository for the integration's bookkeeping tables
class JdbcSync(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /** SHP-01: records webhook [webhookId]; false if it was seen before (then it must not be processed again). */
    fun recordWebhook(
        webhookId: String,
        shopDomain: String,
        topic: String,
        cityId: CityId?,
    ): Boolean =
        jdbc
            .sql(
                "INSERT INTO shopify_webhooks (webhook_id, shop_domain, topic, city_id) VALUES (:id, :shop, :topic, :city) " +
                    "ON CONFLICT DO NOTHING",
            ).param("id", webhookId)
            .param("shop", shopDomain)
            .param("topic", topic)
            .param("city", cityId?.value)
            .update() == 1

    /** The link for a Shopify order, locked, or null. */
    fun findLink(
        shopId: UUID,
        shopifyOrderId: String,
    ): OrderLinkRow? =
        jdbc
            .sql("SELECT * FROM shopify_order_links WHERE shop_id = :shop AND shopify_order_id = :oid FOR UPDATE")
            .param("shop", shopId)
            .param("oid", shopifyOrderId)
            .query { rs, _ -> link(rs) }
            .optional()
            .orElse(null)

    /** One link, or null. */
    fun linkById(id: UUID): OrderLinkRow? =
        jdbc
            .sql("SELECT * FROM shopify_order_links WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> link(rs) }
            .optional()
            .orElse(null)

    /** The link of a network order, locked, or null. */
    fun linkForOrder(orderId: OrderId): OrderLinkRow? =
        jdbc
            .sql("SELECT * FROM shopify_order_links WHERE order_id = :order FOR UPDATE")
            .param("order", orderId.value)
            .query { rs, _ -> link(rs) }
            .optional()
            .orElse(null)

    /** Records (or re-records) what happened to a Shopify order. */
    @Suppress("LongParameterList")
    fun saveLink(
        shopId: UUID,
        cityId: CityId?,
        shopifyOrderId: String,
        shopifyOrderName: String,
        orderId: OrderId?,
        status: LinkStatus,
        reasonCode: String?,
        reason: String?,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO shopify_order_links (id, city_id, shop_id, shopify_order_id, shopify_order_name, order_id, status,
                    reason_code, reason)
                VALUES (:id, :city, :shop, :oid, :name, :order, :status, :code, :reason)
                ON CONFLICT (shop_id, shopify_order_id) DO UPDATE SET order_id = excluded.order_id, status = excluded.status,
                    reason_code = excluded.reason_code, reason = excluded.reason, city_id = excluded.city_id, updated_at = now()
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("city", cityId?.value)
            .param("shop", shopId)
            .param("oid", shopifyOrderId)
            .param("name", shopifyOrderName)
            .param("order", orderId?.value)
            .param("status", status.name)
            .param("code", reasonCode)
            .param("reason", reason)
            .update()
    }

    /** Notes that the order was cancelled on Shopify. */
    fun markCancelledOnShop(id: UUID) {
        jdbc
            .sql("UPDATE shopify_order_links SET cancelled_on_shop = true, updated_at = now() WHERE id = :id")
            .param("id", id)
            .update()
    }

    /** Records tracking written back to Shopify. */
    fun setTracking(
        id: UUID,
        state: TrackingState,
        fulfillmentGid: String?,
    ) {
        jdbc
            .sql(
                "UPDATE shopify_order_links SET tracking_state = :state, " +
                    "fulfillment_gid = coalesce(:gid, fulfillment_gid), updated_at = now() WHERE id = :id",
            ).param("id", id)
            .param("state", state.name)
            .param("gid", fulfillmentGid)
            .update()
    }

    /** The shop's most recent orders, newest first. */
    fun recentLinks(
        shopId: UUID,
        limit: Int,
    ): List<OrderLinkRow> =
        jdbc
            .sql("SELECT * FROM shopify_order_links WHERE shop_id = :shop ORDER BY created_at DESC LIMIT :limit")
            .param("shop", shopId)
            .param("limit", limit)
            .query { rs, _ -> link(rs) }
            .list()

    /** Queues a write; a queued task with the same [dedupeKey] absorbs it (flow 4 debounce). */
    @Suppress("LongParameterList")
    fun enqueue(
        shopId: UUID,
        cityId: CityId?,
        kind: TaskKind,
        dedupeKey: String,
        payload: Map<String, String>,
        dueAt: Instant,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO shopify_tasks (id, city_id, shop_id, kind, dedupe_key, payload, status, due_at)
                VALUES (:id, :city, :shop, :kind, :key, CAST(:payload AS jsonb), 'QUEUED', :due)
                ON CONFLICT (dedupe_key) WHERE status = 'QUEUED' DO NOTHING
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("city", cityId?.value)
            .param("shop", shopId)
            .param("kind", kind.name)
            .param("key", dedupeKey)
            .param("payload", objectMapper.writeValueAsString(payload))
            .param("due", Timestamp.from(dueAt))
            .update() == 1

    /** IDs of queued tasks due by [now], oldest first. */
    fun dueTasks(
        now: Instant,
        limit: Int,
    ): List<UUID> =
        jdbc
            .sql("SELECT id FROM shopify_tasks WHERE status = 'QUEUED' AND due_at <= :now ORDER BY due_at LIMIT :limit")
            .param("now", Timestamp.from(now))
            .param("limit", limit)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .list()

    /** One task, locked (skipped if another runner holds it), or null. */
    @Suppress("UNCHECKED_CAST")
    fun lockTask(id: UUID): TaskRow? =
        jdbc
            .sql("SELECT * FROM shopify_tasks WHERE id = :id FOR UPDATE SKIP LOCKED")
            .param("id", id)
            .query { rs, _ ->
                TaskRow(
                    rs.getObject("id", UUID::class.java),
                    rs.getObject("city_id", UUID::class.java)?.let(::CityId),
                    rs.getObject("shop_id", UUID::class.java),
                    TaskKind.valueOf(rs.getString("kind")),
                    objectMapper.readValue(rs.getString("payload"), Map::class.java) as Map<String, String>,
                    TaskStatus.valueOf(rs.getString("status")),
                    rs.getInt("attempts"),
                )
            }.optional()
            .orElse(null)

    /** Finishes a task as done, dropped or failed for good. */
    fun finishTask(
        id: UUID,
        status: TaskStatus,
        error: String?,
    ) {
        jdbc
            .sql(
                "UPDATE shopify_tasks SET status = :status, attempts = attempts + 1, last_error = :error, done_at = now() " +
                    "WHERE id = :id",
            ).param("id", id)
            .param("status", status.name)
            .param("error", error)
            .update()
    }

    /** Counts a failed try and schedules the next one. */
    fun retryTask(
        id: UUID,
        error: String,
        next: Instant,
    ) {
        jdbc
            .sql("UPDATE shopify_tasks SET attempts = attempts + 1, last_error = :error, due_at = :next WHERE id = :id")
            .param("id", id)
            .param("error", error)
            .param("next", Timestamp.from(next))
            .update()
    }

    /** SHP-05: drops every queued write of a disconnected shop. */
    fun dropQueued(shopId: UUID): Int =
        jdbc
            .sql("UPDATE shopify_tasks SET status = 'DROPPED', done_at = now() WHERE shop_id = :shop AND status = 'QUEUED'")
            .param("shop", shopId)
            .update()

    /** Adds a sync log line. */
    fun log(
        shopId: UUID,
        cityId: CityId?,
        kind: LogKind,
        ok: Boolean,
        message: String,
        reference: String? = null,
    ) {
        jdbc
            .sql(
                "INSERT INTO shopify_sync_log (id, city_id, shop_id, kind, ok, message, reference) " +
                    "VALUES (:id, :city, :shop, :kind, :ok, :message, :ref)",
            ).param("id", UUID.randomUUID())
            .param("city", cityId?.value)
            .param("shop", shopId)
            .param("kind", kind.name)
            .param("ok", ok)
            .param("message", message.take(MAX_MESSAGE))
            .param("ref", reference)
            .update()
    }

    /** The shop's latest log lines (only failures when [errorsOnly]), newest first. */
    fun recentLog(
        shopId: UUID,
        errorsOnly: Boolean,
        limit: Int,
    ): List<LogRow> =
        jdbc
            .sql(
                "SELECT * FROM shopify_sync_log WHERE shop_id = :shop" + (if (errorsOnly) " AND NOT ok" else "") +
                    " ORDER BY at DESC LIMIT :limit",
            ).param("shop", shopId)
            .param("limit", limit)
            .query { rs, _ ->
                LogRow(
                    LogKind.valueOf(rs.getString("kind")),
                    rs.getBoolean("ok"),
                    rs.getString("message"),
                    rs.getString("reference"),
                    rs.getTimestamp("at").toInstant(),
                )
            }.list()

    private fun link(rs: ResultSet) =
        OrderLinkRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = rs.getObject("city_id", UUID::class.java)?.let(::CityId),
            shopId = rs.getObject("shop_id", UUID::class.java),
            shopifyOrderId = rs.getString("shopify_order_id"),
            shopifyOrderName = rs.getString("shopify_order_name"),
            orderId = rs.getObject("order_id", UUID::class.java)?.let(::OrderId),
            status = LinkStatus.valueOf(rs.getString("status")),
            reasonCode = rs.getString("reason_code"),
            reason = rs.getString("reason"),
            fulfillmentGid = rs.getString("fulfillment_gid"),
            trackingState = TrackingState.valueOf(rs.getString("tracking_state")),
            cancelledOnShop = rs.getBoolean("cancelled_on_shop"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )

    private companion object {
        const val MAX_MESSAGE = 1000
    }
}
