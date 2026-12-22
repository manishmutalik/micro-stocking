// Shopify's Admin GraphQL API over HTTPS (`microstock.shopify.admin=http`). Module: integration-shopify
// (module 9). Every call names the API version in microstock.shopify.api-version.

package com.microstock.shopify.infrastructure

import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.application.RemoteLocation
import com.microstock.shopify.application.RemoteVariant
import com.microstock.shopify.application.RenewedToken
import com.microstock.shopify.application.ShopAccess
import com.microstock.shopify.application.ShopifyAdmin
import com.microstock.shopify.application.ShopifyCallFailed
import com.microstock.shopify.application.StockLevel
import com.microstock.shopify.application.TrackingInfo
import com.microstock.shopify.domain.ShopifyMoney
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Calls the real Admin API. */
@Component
@ConditionalOnProperty(name = ["microstock.shopify.admin"], havingValue = "http")
@Suppress("TooManyFunctions")
class HttpShopifyAdmin(
    private val properties: ShopifyProperties,
    private val objectMapper: ObjectMapper,
) : ShopifyAdmin {
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()

    override fun renewToken(
        shopDomain: String,
        refreshToken: String,
    ): RenewedToken {
        if (properties.apiKey.isBlank() || properties.apiSecret.isBlank()) {
            throw ShopifyCallFailed("SHOPIFY_API_KEY and SHOPIFY_API_SECRET must be set to renew tokens", retryable = false)
        }
        val body =
            objectMapper.writeValueAsString(
                mapOf(
                    "client_id" to properties.apiKey,
                    "client_secret" to properties.apiSecret,
                    "grant_type" to "refresh_token",
                    "refresh_token" to refreshToken,
                ),
            )
        val response = send(URI.create("https://$shopDomain/admin/oauth/access_token"), body, emptyMap())
        when (response.statusCode()) {
            in OK_RANGE -> Unit
            // A used, revoked or expired refresh token: only a new token from the app helps.
            in CLIENT_ERRORS -> throw ShopifyCallFailed(
                "Shopify refused to renew the token (HTTP ${response.statusCode()})",
                retryable = false,
            )
            else -> throw ShopifyCallFailed("Shopify answered HTTP ${response.statusCode()} to a token renewal")
        }
        val json = objectMapper.readTree(response.body())
        return RenewedToken(
            accessToken = json["access_token"].asString(),
            expiresInSeconds = json["expires_in"].asLong(),
            refreshToken = json["refresh_token"].asString(),
            refreshExpiresInSeconds = json["refresh_token_expires_in"]?.takeUnless { it.isNull }?.asLong(),
        )
    }

    override fun shopName(access: ShopAccess): String = query(access, "{ shop { name } }", emptyMap())["shop"]["name"].asString()

    override fun variants(access: ShopAccess): List<RemoteVariant> {
        val result = mutableListOf<RemoteVariant>()
        var cursor: String? = null
        do {
            val page = query(access, VARIANTS, mapOf("cursor" to cursor))["productVariants"]
            page["nodes"].forEach { node ->
                result +=
                    RemoteVariant(
                        variantGid = node["id"].asString(),
                        productTitle = node["product"]["title"].asString(),
                        variantTitle = node.text("title")?.takeUnless { it == "Default Title" },
                        sku = node.text("sku"),
                        barcode = node.text("barcode"),
                        inventoryItemGid = node["inventoryItem"]?.text("id"),
                        pricePaise = ShopifyMoney.paise(node.text("price")),
                    )
            }
            cursor = page["pageInfo"]["endCursor"]?.takeUnless { it.isNull }?.asString()
        } while (page["pageInfo"]["hasNextPage"].asBoolean() && cursor != null)
        return result
    }

    override fun locations(access: ShopAccess): List<RemoteLocation> =
        query(access, "{ locations(first: 100) { nodes { id name isActive } } }", emptyMap())["locations"]["nodes"].toList().map {
            RemoteLocation(it["id"].asString(), it["name"].asString(), it["isActive"].asBoolean())
        }

    override fun addLocation(
        access: ShopAccess,
        name: String,
        city: String,
    ): RemoteLocation {
        val input =
            mapOf(
                "name" to name,
                "fulfillsOnlineOrders" to true,
                "address" to mapOf("city" to city, "countryCode" to "IN"),
            )
        val location = mutation(access, LOCATION_ADD, mapOf("input" to input), "locationAdd")["location"]
        return RemoteLocation(location["id"].asString(), location["name"].asString(), true)
    }

    override fun setStock(
        access: ShopAccess,
        levels: List<StockLevel>,
        idempotencyKey: String,
    ) {
        if (levels.isEmpty()) return
        // An item must be stocked at a location before its quantity can be set there.
        levels.forEach { level ->
            mutation(
                access,
                INVENTORY_ACTIVATE,
                mapOf("item" to level.inventoryItemGid, "location" to level.locationGid),
                "inventoryActivate",
            )
        }
        levels.chunked(MAX_QUANTITIES_PER_CALL).forEachIndexed { index, chunk ->
            val input =
                mapOf(
                    "name" to "available",
                    "reason" to "correction",
                    "referenceDocumentUri" to "microstock://stock-sync/$idempotencyKey",
                    // changeFromQuantity = null: the network's figure wins whatever Shopify shows now.
                    "quantities" to
                        chunk.map {
                            mapOf(
                                "inventoryItemId" to it.inventoryItemGid,
                                "locationId" to it.locationGid,
                                "quantity" to it.quantity,
                                "changeFromQuantity" to null,
                            )
                        },
                )
            mutation(access, SET_QUANTITIES, mapOf("input" to input, "key" to "$idempotencyKey-$index"), "inventorySetQuantities")
        }
    }

    override fun fulfil(
        access: ShopAccess,
        orderId: String,
        tracking: TrackingInfo,
    ): String {
        val order = query(access, FULFILMENT_ORDERS, mapOf("id" to "gid://shopify/Order/$orderId"))["order"]
        if (order == null || order.isNull) throw ShopifyCallFailed("Shopify order $orderId not found", retryable = false)
        order["fulfillments"].firstOrNull()?.let { return it["id"].asString() }
        val open =
            order["fulfillmentOrders"]["nodes"].filter { it["status"].asString() in setOf("OPEN", "IN_PROGRESS", "SCHEDULED") }
        if (open.isEmpty()) throw ShopifyCallFailed("Shopify order $orderId has nothing left to fulfil", retryable = false)
        val input =
            mapOf(
                "lineItemsByFulfillmentOrder" to open.map { mapOf("fulfillmentOrderId" to it["id"].asString()) },
                "trackingInfo" to mapOf("company" to tracking.company, "number" to tracking.number, "url" to tracking.url),
                "notifyCustomer" to true,
            )
        return mutation(access, FULFILMENT_CREATE, mapOf("fulfillment" to input), "fulfillmentCreate")["fulfillment"]["id"].asString()
    }

    override fun fulfilmentEvent(
        access: ShopAccess,
        fulfilmentGid: String,
        status: String,
    ) {
        mutation(
            access,
            FULFILMENT_EVENT,
            mapOf("event" to mapOf("fulfillmentId" to fulfilmentGid, "status" to status)),
            "fulfillmentEventCreate",
        )
    }

    override fun ensureWebhooks(
        access: ShopAccess,
        uri: String,
        topics: List<String>,
    ): List<String> {
        val existing =
            query(access, "{ webhookSubscriptions(first: 100) { nodes { topic uri } } }", emptyMap())["webhookSubscriptions"]["nodes"]
                .filter { it["uri"].asString() == uri }
                .map { it["topic"].asString() }
                .toSet()
        val missing = topics.filterNot { it in existing }
        missing.forEach { topic ->
            mutation(
                access,
                WEBHOOK_CREATE,
                mapOf("topic" to topic, "webhookSubscription" to mapOf("uri" to uri)),
                "webhookSubscriptionCreate",
            )
        }
        return missing
    }

    override fun registerCarrierService(
        access: ShopAccess,
        name: String,
        callbackUrl: String,
    ): String {
        // Reuse ours if a previous install left it behind (Shopify refuses a second one with the same name).
        query(access, "{ carrierServices(first: 50) { nodes { id name } } }", emptyMap())["carrierServices"]["nodes"]
            .firstOrNull { it["name"].asString() == name }
            ?.let { existing ->
                mutation(
                    access,
                    CARRIER_UPDATE,
                    mapOf("input" to mapOf("id" to existing["id"].asString(), "callbackUrl" to callbackUrl, "active" to true)),
                    "carrierServiceUpdate",
                )
                return existing["id"].asString()
            }
        val input = mapOf("name" to name, "callbackUrl" to callbackUrl, "supportsServiceDiscovery" to true, "active" to true)
        return mutation(access, CARRIER_CREATE, mapOf("input" to input), "carrierServiceCreate")["carrierService"]["id"].asString()
    }

    private fun mutation(
        access: ShopAccess,
        document: String,
        variables: Map<String, Any?>,
        field: String,
    ): JsonNode {
        val payload = query(access, document, variables)[field]
        val errors = payload["userErrors"]?.filter { !it.isNull } ?: emptyList()
        if (errors.isNotEmpty()) {
            throw ShopifyCallFailed("$field: " + errors.joinToString("; ") { it["message"].asString() }, retryable = false)
        }
        return payload
    }

    private fun query(
        access: ShopAccess,
        document: String,
        variables: Map<String, Any?>,
    ): JsonNode {
        val body = objectMapper.writeValueAsString(mapOf("query" to document, "variables" to variables))
        val response =
            send(
                URI.create("https://${access.shopDomain}/admin/api/${properties.apiVersion}/graphql.json"),
                body,
                mapOf("X-Shopify-Access-Token" to access.accessToken),
            )
        when (response.statusCode()) {
            in OK_RANGE -> Unit
            // The app was removed, the token revoked or the store closed: trying again can't help.
            UNAUTHORIZED, PAYMENT_REQUIRED, FORBIDDEN, NOT_FOUND, LOCKED ->
                throw ShopifyCallFailed("Shopify refused the call (HTTP ${response.statusCode()})", retryable = false)
            else -> throw ShopifyCallFailed("Shopify answered HTTP ${response.statusCode()}")
        }
        val json = objectMapper.readTree(response.body())
        json["errors"]?.takeIf { !it.isNull && !it.isEmpty }?.let { errors ->
            val throttled = errors.any { it["extensions"]?.text("code") == "THROTTLED" }
            throw ShopifyCallFailed("Shopify GraphQL error: ${errors.first().text("message")}", retryable = throttled)
        }
        return json["data"]
    }

    private fun send(
        uri: URI,
        body: String,
        headers: Map<String, String>,
    ): HttpResponse<String> {
        val request =
            HttpRequest
                .newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        return try {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (e: IOException) {
            throw ShopifyCallFailed("Shopify could not be reached: ${e.message}", cause = e)
        }
    }

    private fun JsonNode.text(field: String): String? = this[field]?.takeUnless { it.isNull }?.asString()?.ifBlank { null }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(20)
        val OK_RANGE = 200..299
        val CLIENT_ERRORS = 400..499
        const val UNAUTHORIZED = 401
        const val PAYMENT_REQUIRED = 402
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val LOCKED = 423
        const val MAX_QUANTITIES_PER_CALL = 250

        val VARIANTS =
            """
            query Variants(${'$'}cursor: String) {
              productVariants(first: 100, after: ${'$'}cursor) {
                pageInfo { hasNextPage endCursor }
                nodes { id title sku barcode price inventoryItem { id } product { title } }
              }
            }
            """.trimIndent()

        val LOCATION_ADD =
            """
            mutation LocationAdd(${'$'}input: LocationAddInput!) {
              locationAdd(input: ${'$'}input) { location { id name } userErrors { field message } }
            }
            """.trimIndent()

        val INVENTORY_ACTIVATE =
            """
            mutation Activate(${'$'}item: ID!, ${'$'}location: ID!) {
              inventoryActivate(inventoryItemId: ${'$'}item, locationId: ${'$'}location) { inventoryLevel { id } userErrors { field message } }
            }
            """.trimIndent()

        val SET_QUANTITIES =
            """
            mutation SetQuantities(${'$'}input: InventorySetQuantitiesInput!, ${'$'}key: String!) {
              inventorySetQuantities(input: ${'$'}input) @idempotent(key: ${'$'}key) { userErrors { code field message } }
            }
            """.trimIndent()

        val FULFILMENT_ORDERS =
            """
            query FulfilmentOrders(${'$'}id: ID!) {
              order(id: ${'$'}id) { id fulfillments(first: 5) { id } fulfillmentOrders(first: 20) { nodes { id status } } }
            }
            """.trimIndent()

        val FULFILMENT_CREATE =
            """
            mutation Fulfil(${'$'}fulfillment: FulfillmentInput!) {
              fulfillmentCreate(fulfillment: ${'$'}fulfillment) { fulfillment { id status } userErrors { field message } }
            }
            """.trimIndent()

        val FULFILMENT_EVENT =
            """
            mutation Event(${'$'}event: FulfillmentEventInput!) {
              fulfillmentEventCreate(fulfillmentEvent: ${'$'}event) { fulfillmentEvent { id status } userErrors { field message } }
            }
            """.trimIndent()

        val WEBHOOK_CREATE =
            """
            mutation WebhookCreate(${'$'}topic: WebhookSubscriptionTopic!, ${'$'}webhookSubscription: WebhookSubscriptionInput!) {
              webhookSubscriptionCreate(topic: ${'$'}topic, webhookSubscription: ${'$'}webhookSubscription) {
                webhookSubscription { id } userErrors { field message }
              }
            }
            """.trimIndent()

        val CARRIER_CREATE =
            """
            mutation CarrierCreate(${'$'}input: DeliveryCarrierServiceCreateInput!) {
              carrierServiceCreate(input: ${'$'}input) { carrierService { id name } userErrors { field message } }
            }
            """.trimIndent()

        val CARRIER_UPDATE =
            """
            mutation CarrierUpdate(${'$'}input: DeliveryCarrierServiceUpdateInput!) {
              carrierServiceUpdate(input: ${'$'}input) { carrierService { id } userErrors { field message } }
            }
            """.trimIndent()
    }
}
