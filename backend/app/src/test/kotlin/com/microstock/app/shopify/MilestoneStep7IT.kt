// Step 7 milestone: a Shopify store connects, its orders flow in and stock and tracking flow back
// (handover module 9 acceptance, with the fake Shopify Admin API). Rules: SHP-01 to SHP-05, ORD-06, BRP-02.

package com.microstock.app.shopify

import com.microstock.app.dispatch.DispatchTestSupport
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.inventory.api.InventoryApi
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shopify.application.StockLevel
import com.microstock.shopify.application.SyncRunner
import com.microstock.shopify.application.TrackingInfo
import com.microstock.shopify.domain.WebhookSignature
import com.microstock.shopify.infrastructure.FakeShopifyAdmin
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

class MilestoneStep7IT : DispatchTestSupport() {
    @Autowired lateinit var fakeShopify: FakeShopifyAdmin

    @Autowired lateinit var runner: SyncRunner

    @Autowired lateinit var catalogue: CatalogueApi

    @Autowired lateinit var inventory: InventoryApi

    @Autowired lateinit var inbox: ExceptionsInbox

    @Autowired lateinit var jdbc: JdbcClient

    private val apiSecret = "test-shopify-api-secret"
    private val appSecret = "test-shopify-app-secret"
    private val app = mapOf("X-Microstock-App-Secret" to appSecret)
    private val ghee = PunePilotSeed.BRAND_LITTLE_GHEE_FARM
    private lateinit var shop: String

    @BeforeEach
    fun freshStore() {
        // One connected store per brand: disconnect whatever an earlier test connected.
        jdbc.sql("UPDATE shopify_shops SET status = 'INACTIVE' WHERE status = 'ACTIVE'").update()
        jdbc.sql("UPDATE shopify_tasks SET status = 'DROPPED' WHERE status = 'QUEUED'").update()
        jdbc.sql("UPDATE settings SET value = '0' WHERE key = 'shopify.stockBuffer' AND city_id IS NULL").update()
        relayEvents()
        fakeShopify.reset()
        shop = "ghee-${Random.nextInt(100_000, 999_999)}.myshopify.com"
    }

    @Test
    fun `SHP-02 a store installs, links to a verified Fulfil brand with its code, and matches products by barcode`() {
        val installed = install()
        assertThat(installed["status"].asString()).isEqualTo("PENDING_LINK")

        // BRP-02: a Storefront brand can't connect Shopify; the Fulfil brand gets a code.
        val storefrontBrand = signInWithOtp("9810000002", "BRAND")
        val refused = getJson("/api/v1/brands/${PunePilotSeed.BRAND_MONSOON_MILL}/shopify", storefrontBrand)
        assertThat(refused["eligible"].asBoolean()).isFalse()
        assertThat(refused["eligibilityNote"].asString()).contains("Fulfil plan")
        postRaw("/api/v1/brands/${PunePilotSeed.BRAND_MONSOON_MILL}/shopify/link-code", "", storefrontBrand)
            .andExpect { status { isConflict() } }

        val linked = link()
        assertThat(linked["status"].asString()).isEqualTo("ACTIVE")
        // A used code can't link another store.
        postRaw("/api/v1/shopify/app/shops/$shop/link", """{"code":"MS-AAAA-AAAA"}""", null, app).andExpect { status { isBadRequest() } }
        // Without the app secret, the app endpoints answer nobody.
        postRaw("/api/v1/shopify/app/shops/$shop/link", """{"code":"MS-AAAA-AAAA"}""", null).andExpect { status { isUnauthorized() } }

        // Every seeded product matched by barcode; the store's gift wrap stays unmatched and is listed.
        val brandUser = gheeUser()
        val variants = getJson("/api/v1/brands/$ghee/shopify/variants", brandUser)
        val activeSkus = catalogue.skusOfBrand(ghee).count { it.status.name == "ACTIVE" }
        assertThat(variants["variants"].count { !it["skuId"].isNull }).isEqualTo(activeSkus)
        assertThat(variants["variants"].single { it["skuId"].isNull }["productTitle"].asString()).isEqualTo("Gift wrap")

        // The store is set up: order and uninstall webhooks to the app, and the delivery-rate callback.
        runner.runDue()
        val webhooks = fakeShopify.calls.single { it.operation == "webhookSubscriptionCreate" && it.shopDomain == shop }
        assertThat(webhooks.detail["uri"]).isEqualTo("https://shopify-app.example/webhooks")
        assertThat(
            webhooks.detail["topics"] as List<*>,
        ).containsExactly("APP_UNINSTALLED", "ORDERS_CREATE", "ORDERS_PAID", "ORDERS_CANCELLED")
        assertThat(fakeShopify.calls.filter { it.operation == "carrierServiceCreate" && it.shopDomain == shop })
            .singleElement()
            .extracting { it.detail["callbackUrl"] }
            .isEqualTo("https://shopify-app.example/carrier/rates")
        val view = getJson("/api/v1/brands/$ghee/shopify", brandUser)
        assertThat(view["shopDomain"].asString()).isEqualTo(shop)
        assertThat(view["deliveryOptions"]["active"].asBoolean()).isTrue()
        assertThat(view["locations"][0]["locationName"].asString()).isEqualTo("Same-day delivery · Pune")
    }

    @Test
    fun `SHP-04 stock pushed to Shopify is the city's sellable stock minus the buffer`() {
        connect()
        val sku = catalogue.skusOfBrand(ghee).first { it.status.name == "ACTIVE" }
        val available = inventory.availabilityInCity(sku.id, PunePilotSeed.CITY_PUNE)
        assertThat(available).isPositive()
        runner.runDue()
        assertThat(pushed(sku.barcode)).isEqualTo(available)

        // Ops raise the buffer; the next push shows two fewer.
        putJson(
            "/api/v1/settings/shopify.stockBuffer",
            """{"value":"2","reason":"Pilot safety margin"}""",
            staffBearer("admin@microstock.example"),
        )
        fakeShopify.reset()
        postJson("/api/v1/brands/$ghee/shopify/stock/push", "", gheeUser())
        runner.runDue()
        assertThat(pushed(sku.barcode)).isEqualTo((available - 2).coerceAtLeast(0))
    }

    @Test
    @Suppress("LongMethod")
    fun `SHP-01 a paid order is imported once, however often Shopify sends it`() {
        connect()
        val order = shopifyOrder(lines = listOf(line(0, 1)))
        val first = webhook("orders/create", order, webhookId = "wh-${UUID.randomUUID()}")
        assertThat(first["outcome"].asString()).isEqualTo("IMPORTED")

        // The same webhook again, and the orders/paid webhook for the same order: no second order.
        val repeatId = "wh-${UUID.randomUUID()}"
        webhook("orders/paid", order, webhookId = repeatId)
        val repeat = webhook("orders/paid", order, webhookId = repeatId)
        assertThat(repeat["duplicate"].asBoolean()).isTrue()
        assertThat(ordersFor(order)).hasSize(1)

        // A wrong signature is refused and changes nothing.
        postRaw(
            "/api/v1/shopify/app/webhooks",
            order,
            null,
            app + shopifyHeaders("orders/create", "wh-${UUID.randomUUID()}") + ("X-Shopify-Hmac-Sha256" to "bad"),
        ).andExpect { status { isUnauthorized() } }

        // The imported order is a paid Fulfil order, assigned to a stockist, with the customer stored against the brand (ORD-06).
        relayEvents()
        val orderId = ordersFor(order).single()
        val row =
            jdbc
                .sql(
                    "SELECT channel, status, external_ref, customer_id FROM orders WHERE id = :id",
                ).param("id", orderId)
                .query()
                .singleRow()
        assertThat(row["channel"]).isEqualTo("FULFIL")
        assertThat(row["status"]).isEqualTo("ASSIGNED")
        val customer =
            jdbc
                .sql(
                    "SELECT brand_id, user_id, phone, external_ref FROM customers WHERE id = :id",
                ).param("id", row["customer_id"])
                .query()
                .singleRow()
        assertThat(customer["brand_id"]).isEqualTo(ghee.value)
        assertThat(customer["user_id"]).isNull()
        assertThat(customer["phone"]).isEqualTo("+919876543210")
        assertThat(customer["external_ref"] as String).isEqualTo("shopify:$shop:customer:777")
        val brandOrders = getJson("/api/v1/brands/$ghee/shopify", gheeUser())["recentOrders"]
        assertThat(brandOrders[0]["status"].asString()).isEqualTo("IMPORTED")
    }

    @Test
    fun `SHP-03 an order that can't be served is left whole to the brand, with the reason`() {
        connect()
        val before = countRows("orders") to countRows("customers")

        // An unmatched item (gift wrap).
        val unmatched =
            shopifyOrder(lines = listOf(line(0, 1), """{"variant_id":44000000999,"title":"Gift wrap","quantity":1,"price":"49.00"}"""))
        assertThat(webhook("orders/create", unmatched)["outcome"].asString()).isEqualTo("LEFT_TO_BRAND")

        // Outside every open area.
        val faraway = shopifyOrder(lines = listOf(line(0, 1)), lat = 19.0760, lng = 72.8777)
        assertThat(webhook("orders/create", faraway)["outcome"].asString()).isEqualTo("LEFT_TO_BRAND")

        // More than any stockist holds: dispatch had started planning, and everything is rolled back.
        val tooMany = shopifyOrder(lines = listOf(line(0, 100_000)))
        assertThat(webhook("orders/create", tooMany)["outcome"].asString()).isEqualTo("LEFT_TO_BRAND")

        // Not paid yet (cash on delivery stays with the brand), then paid: imported on orders/paid.
        val pending = shopifyOrder(lines = listOf(line(0, 1)), financial = "pending")
        assertThat(webhook("orders/create", pending)["outcome"].asString()).isEqualTo("LEFT_TO_BRAND")
        assertThat(countRows("orders") to countRows("customers")).isEqualTo(before)
        assertThat(webhook("orders/paid", pending.replace("\"pending\"", "\"paid\""))["outcome"].asString()).isEqualTo("IMPORTED")

        val reasons = getJson("/api/v1/brands/$ghee/shopify", gheeUser())["recentOrders"].toList().map { it["reason"]?.asString() }
        assertThat(reasons).anyMatch { it?.startsWith("An item isn't matched to one of your products: Gift wrap") == true }
        assertThat(
            reasons,
        ).contains("The address is outside every open delivery area", "No stockist near the address has every item in stock")
        // An unmatched item is something the brand can fix, so it shows as a sync error.
        assertThat(getJson("/api/v1/brands/$ghee/shopify", gheeUser())["syncErrors"].toList().map { it["message"].asString() })
            .anyMatch { it.contains("Gift wrap") }
    }

    @Test
    fun `flow 5 pickup and delivery write the tracking link back to the Shopify order`() {
        connect()
        val order = shopifyOrder(lines = listOf(line(0, 1)))
        webhook("orders/create", order)
        relayEvents()
        val orderId = ordersFor(order).single().toString()
        val token =
            jdbc
                .sql(
                    "SELECT tracking_token FROM orders WHERE id = :id",
                ).param("id", UUID.fromString(orderId))
                .query(String::class.java)
                .single()

        val packed = pack(orderId)
        relayEvents()
        val tripId = planAndBook(packed["slotId"].asString(), orderId)
        val stockist = stockistBearer(liveAssignment(orderId)["stockistId"].asString())
        postJson("/api/v1/trips/$tripId/handover", """{"photoKey":"${photo(stockist)}"}""", stockist)
        relayEvents()
        runner.runDue()
        val fulfilment = fakeShopify.calls.single { it.operation == "fulfillmentCreate" && it.shopDomain == shop }
        assertThat(fulfilment.detail["orderId"]).isEqualTo(ORDER_ID_OF[order])
        val tracking = fulfilment.detail["tracking"] as TrackingInfo
        assertThat(tracking.url).isEqualTo("https://store.example/t/$token")
        assertThat(tracking.company).isEqualTo("Same-day delivery")

        postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId","status":"DELIVERED"}""", staffBearer())
        relayEvents()
        runner.runDue()
        assertThat(fakeShopify.calls.filter { it.operation == "fulfillmentEventCreate" }.map { it.detail["status"] }).contains("DELIVERED")
        assertThat(getJson("/api/v1/brands/$ghee/shopify", gheeUser())["recentOrders"][0]["tracking"].asString()).isEqualTo("DELIVERED")
    }

    @Test
    fun `flow 6 same-day and express are offered only where the whole cart can be delivered`() {
        connect()
        val variant = variantIdOf(0)
        val served = rates("411045", """[{"variant_id":$variant,"quantity":1,"requires_shipping":true}]""")
        assertThat(served.map { it["service_code"].asString() }).containsExactly("MICROSTOCK_SAME_DAY", "MICROSTOCK_EXPRESS")
        assertThat(served[0]["currency"].asString()).isEqualTo("INR")
        assertThat(served[0]["total_price"].asString().toLong()).isPositive()

        assertThat(rates("110001", """[{"variant_id":$variant,"quantity":1}]""")).isEmpty() // PIN code not served
        assertThat(rates("411045", """[{"variant_id":44000000999,"quantity":1}]""")).isEmpty() // unmatched item
        assertThat(rates("411045", """[{"variant_id":$variant,"quantity":100000}]""")).isEmpty() // not enough stock

        // The brand switches express off and sets its own same-day price.
        putJson(
            "/api/v1/brands/$ghee/shopify/delivery-options",
            """{"offerSameDay":true,"offerExpress":false,"sameDayRatePaise":2900}""",
            gheeUser(),
        )
        val custom = rates("411045", """[{"variant_id":$variant,"quantity":1}]""")
        assertThat(custom.map { it["service_code"].asString() to it["total_price"].asString() }).containsExactly(
            "MICROSTOCK_SAME_DAY" to "2900",
        )
    }

    @Test
    fun `SHP-05 uninstalling stops every sync at once and imported orders still complete`() {
        connect()
        val order = shopifyOrder(lines = listOf(line(0, 1)))
        webhook("orders/create", order)
        relayEvents()
        val orderId = ordersFor(order).single().toString()

        webhook("app/uninstalled", """{"id":1,"domain":"$shop"}""")
        val status =
            jdbc
                .sql(
                    "SELECT status, token_ciphertext IS NULL AS wiped FROM shopify_shops WHERE shop_domain = :d",
                ).param("d", shop)
                .query()
                .singleRow()
        assertThat(status["status"]).isEqualTo("INACTIVE")
        assertThat(status["wiped"]).isEqualTo(true)
        assertThat(
            jdbc
                .sql(
                    "SELECT count(*) FROM shopify_tasks t JOIN shopify_shops s ON s.id = t.shop_id " +
                        "WHERE s.shop_domain = :d AND t.status = 'QUEUED'",
                ).param("d", shop)
                .query(Long::class.java)
                .single(),
        ).isZero()

        // The order is still packed and delivered; nothing goes to Shopify any more.
        fakeShopify.reset()
        pack(orderId)
        relayEvents()
        runner.runDue()
        assertThat(fakeShopify.calls.filter { it.shopDomain == shop }).isEmpty()
        assertThat(
            jdbc
                .sql("SELECT status FROM orders WHERE id = :id")
                .param("id", UUID.fromString(orderId))
                .query(String::class.java)
                .single(),
        ).isEqualTo("PACKED")
        // A new order from the uninstalled store is not imported.
        assertThat(webhook("orders/create", shopifyOrder(lines = listOf(line(0, 1))))["outcome"].asString()).isEqualTo("LEFT_TO_BRAND")
    }

    @Test
    fun `a write Shopify keeps refusing goes to the ops exceptions inbox after the last try`() {
        connect()
        runner.runDue()
        fakeShopify.failNext(100)
        postJson("/api/v1/brands/$ghee/shopify/stock/push", "", gheeUser())
        repeat(6) {
            jdbc.sql("UPDATE shopify_tasks SET due_at = now() WHERE status = 'QUEUED'").update()
            runner.runDue()
        }
        val failed =
            inbox.open(PunePilotSeed.CITY_PUNE).filter {
                it.kind.name == "SHOPIFY_SYNC" &&
                    it.title.startsWith("Stock update failed")
            }
        assertThat(failed).isNotEmpty()
        assertThat(failed.first().detail).contains("after 5 tries")
        assertThat(getJson("/api/v1/brands/$ghee/shopify", gheeUser())["syncErrors"].toList().map { it["message"].asString() })
            .anyMatch { it.startsWith("Stock update failed") }
        fakeShopify.reset()
    }

    @Test
    fun `an access token about to expire is renewed, and an old non-expiring one is swapped when the app opens`() {
        // An old non-expiring token: Shopify refuses it for new apps, so the app must fetch a new one.
        install(expiresAt = null)
        link()
        assertThat(appShop()["needsToken"].asBoolean()).isTrue()

        // The app fetched an expiring token; once it is about to run out, the next call renews it.
        install()
        assertThat(appShop()["needsToken"].asBoolean()).isFalse()
        jdbc
            .sql("UPDATE shopify_shops SET token_expires_at = now() + interval '1 minute' WHERE shop_domain = :d")
            .param("d", shop)
            .update()
        fakeShopify.reset()
        postJson("/api/v1/brands/$ghee/shopify/products/sync", "", gheeUser())
        assertThat(fakeShopify.calls.filter { it.operation == "renewToken" && it.shopDomain == shop }).hasSize(1)
        val expires =
            jdbc
                .sql("SELECT token_expires_at FROM shopify_shops WHERE shop_domain = :d")
                .param("d", shop)
                .query(java.sql.Timestamp::class.java)
                .single()
                .toInstant()
        assertThat(expires).isAfter(Instant.now().plus(Duration.ofMinutes(50)))
        // A fresh token isn't renewed again.
        postJson("/api/v1/brands/$ghee/shopify/products/sync", "", gheeUser())
        assertThat(fakeShopify.calls.filter { it.operation == "renewToken" }).hasSize(1)
    }

    // --- helpers -----------------------------------------------------------------------------------------

    // One sign-in for the whole class: the OTP rate limit (IDN-01) allows only a few codes per phone per hour.
    private fun gheeUser(): String = gheeBearer ?: signInWithOtp("9810000003", "BRAND").also { gheeBearer = it }

    // Shopify's expiring offline token (ADR 0018): an hour of access and a refresh token that renews it.
    private fun install(expiresAt: Instant? = Instant.now().plusSeconds(3600)): JsonNode {
        val expiring =
            expiresAt?.let {
                ""","expiresAt":"$it","refreshToken":"shprt_${UUID.randomUUID()}",""" +
                    """"refreshTokenExpiresAt":"${Instant.now().plus(Duration.ofDays(90))}""""
            } ?: ""
        return postJson(
            "/api/v1/shopify/app/installs",
            """{"shop":"$shop","accessToken":"shpat_${UUID.randomUUID()}","scopes":"read_products,write_inventory"$expiring}""",
            null,
            app,
        )
    }

    private fun appShop(): JsonNode {
        val result =
            mockMvc
                .get("/api/v1/shopify/app/shops/$shop") { header("X-Microstock-App-Secret", appSecret) }
                .andExpect { status { isOk() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)
    }

    private fun link(): JsonNode {
        val code = postJson("/api/v1/brands/$ghee/shopify/link-code", "", gheeUser())["code"].asString()
        return postJson("/api/v1/shopify/app/shops/$shop/link", """{"code":"${code.lowercase()}"}""", null, app)
    }

    private fun connect() {
        install()
        link()
    }

    private fun variantIdOf(index: Int): String {
        val sku = catalogue.skusOfBrand(ghee).filter { it.status.name == "ACTIVE" }.sortedBy { it.name + it.packSize }[index]
        return jdbc
            .sql(
                "SELECT v.variant_gid FROM shopify_variants v JOIN shopify_shops s ON s.id = v.shop_id " +
                    "WHERE s.shop_domain = :d AND v.barcode = :b",
            ).param("d", shop)
            .param("b", sku.barcode)
            .query(String::class.java)
            .single()
            .substringAfterLast('/')
    }

    private fun line(
        index: Int,
        quantity: Int,
    ) = """{"variant_id":${variantIdOf(index)},"title":"Item $index","quantity":$quantity,"price":"420.00","requires_shipping":true}"""

    private fun shopifyOrder(
        lines: List<String>,
        financial: String = "paid",
        lat: Double = BANER_LAT,
        lng: Double = BANER_LNG,
    ): String {
        val id = Random.nextLong(5_000_000_000_000, 5_999_999_999_999)
        val json =
            """
            {"id":$id,"name":"#${Random.nextInt(1000, 9999)}","financial_status":"$financial","currency":"INR","cancelled_at":null,
             "customer":{"id":777},"phone":null,"note":"Ring twice",
             "shipping_address":{"name":"Asha Kulkarni","address1":"Sai Heights, Baner Road","address2":"B-402","city":"Pune",
               "zip":"411045","country_code":"IN","phone":"98765 43210","latitude":$lat,"longitude":$lng},
             "line_items":[${lines.joinToString(",")}],
             "shipping_lines":[{"code":"MICROSTOCK_SAME_DAY","title":"Same-day delivery"}]}
            """.trimIndent()
        ORDER_ID_OF[json] = id.toString()
        return json
    }

    private fun shopifyHeaders(
        topic: String,
        webhookId: String,
    ) = mapOf("X-Shopify-Topic" to topic, "X-Shopify-Shop-Domain" to shop, "X-Shopify-Webhook-Id" to webhookId)

    private fun webhook(
        topic: String,
        body: String,
        webhookId: String = "wh-${UUID.randomUUID()}",
    ): JsonNode =
        postJson(
            "/api/v1/shopify/app/webhooks",
            body,
            null,
            app + shopifyHeaders(topic, webhookId) + ("X-Shopify-Hmac-Sha256" to WebhookSignature.sign(body.toByteArray(), apiSecret)),
        )

    private fun rates(
        postcode: String,
        items: String,
    ): List<JsonNode> {
        val body = """{"rate":{"destination":{"country":"IN","postal_code":"$postcode","city":"Pune"},"items":$items,"currency":"INR"}}"""
        val headers =
            app + ("X-Shopify-Shop-Domain" to shop) + ("X-Shopify-Hmac-Sha256" to WebhookSignature.sign(body.toByteArray(), apiSecret))
        return postJson("/api/v1/shopify/app/rates", body, null, headers)["rates"].toList()
    }

    private fun ordersFor(order: String): List<UUID> =
        jdbc
            .sql("SELECT id FROM orders WHERE external_ref = :ref")
            .param("ref", "shopify:$shop:${ORDER_ID_OF.getValue(order)}")
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .list()

    private fun countRows(table: String): Long = jdbc.sql("SELECT count(*) FROM $table").query(Long::class.java).single()

    private fun pushed(barcode: String): Int? {
        val item =
            jdbc
                .sql(
                    "SELECT v.inventory_item_gid FROM shopify_variants v JOIN shopify_shops s ON s.id = v.shop_id " +
                        "WHERE s.shop_domain = :d AND v.barcode = :b",
                ).param("d", shop)
                .param("b", barcode)
                .query(String::class.java)
                .single()
        @Suppress("UNCHECKED_CAST")
        return fakeShopify.calls
            .filter { it.operation == "inventorySetQuantities" && it.shopDomain == shop }
            .lastOrNull()
            ?.let { (it.detail["levels"] as List<StockLevel>).single { level -> level.inventoryItemGid == item }.quantity }
    }

    private fun putJson(
        path: String,
        body: String,
        bearer: String,
    ) {
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
                    .header("Authorization", bearer),
            ).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers
                    .status()
                    .is2xxSuccessful,
            )
    }

    private companion object {
        val ORDER_ID_OF = mutableMapOf<String, String>()
        var gheeBearer: String? = null
    }
}
