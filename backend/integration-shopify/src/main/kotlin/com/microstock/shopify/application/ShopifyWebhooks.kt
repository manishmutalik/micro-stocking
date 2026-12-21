// Every Shopify webhook, as forwarded by the Shopify app. Module: integration-shopify (module 9).
// Rules: SHP-01 (signature checked, processed once per webhook ID), SHP-05 (app/uninstalled), and Shopify's
// mandatory privacy webhooks.

package com.microstock.shopify.application

import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shopify.ShopifyProperties
import com.microstock.shopify.domain.ShopDomain
import com.microstock.shopify.domain.WebhookSignature
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.ShopRow
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper

/** A webhook as received: Shopify's headers and the exact body bytes (the signature covers them). */
data class IncomingWebhook(
    val topic: String,
    val shopDomain: String,
    val webhookId: String,
    val signature: String?,
    val body: ByteArray,
)

/** What happened to a webhook. */
data class WebhookResult(
    val processed: Boolean,
    val duplicate: Boolean,
    val outcome: String,
)

/** Checks and routes webhooks. */
@Service
class ShopifyWebhooks(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val connections: ShopConnections,
    private val intake: OrderIntake,
    private val inbox: ExceptionsInbox,
    private val properties: ShopifyProperties,
    private val objectMapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * SHP-01: refuses a webhook whose signature doesn't match the app secret, and processes each webhook ID
     * once: a repeat (Shopify retries, or sends the same event twice) changes nothing. Recording the ID and
     * processing share one transaction, so a webhook that fails midway is processed again on Shopify's retry.
     *
     * @throws DomainException UNTRUSTED when the signature is missing or wrong
     */
    @Transactional
    fun receive(webhook: IncomingWebhook): WebhookResult {
        if (!WebhookSignature.verify(webhook.body, webhook.signature, properties.apiSecret)) {
            throw DomainException(ShopifyErrors.UNTRUSTED, "The webhook signature doesn't match.")
        }
        val domain = ShopDomain.normalise(webhook.shopDomain) ?: throw DomainException(ShopifyErrors.UNTRUSTED, "Unknown shop.")
        val shop = shops.findByDomain(domain)
        if (!sync.recordWebhook(webhook.webhookId, domain, webhook.topic, shop?.cityId)) {
            return WebhookResult(processed = false, duplicate = true, outcome = "Already processed")
        }
        val json = objectMapper.readTree(webhook.body)
        val outcome =
            when (webhook.topic) {
                "app/uninstalled" -> {
                    connections.uninstalled(domain)
                    "Uninstalled"
                }
                "orders/create", "orders/paid", "orders/updated" ->
                    shop?.let { intake.received(it, ShopifyPayloads.order(json)).status } ?: "Unknown shop"
                "orders/cancelled" -> {
                    shop?.let { intake.cancelled(it, ShopifyPayloads.order(json)) }
                    "Noted"
                }
                "customers/data_request", "customers/redact", "shop/redact" -> privacy(shop, webhook.topic, json)
                else -> "Ignored"
            }
        log.info("Shopify webhook {} {} from {}: {}", webhook.topic, webhook.webhookId, domain, outcome)
        return WebhookResult(processed = true, duplicate = false, outcome = outcome)
    }

    // Shopify's mandatory privacy webhooks. Store data is deleted at once; a customer's data request or
    // erasure goes to ops, because orders may still be in delivery or needed for invoices (handled within
    // Shopify's 30 days).
    private fun privacy(
        shop: ShopRow?,
        topic: String,
        json: tools.jackson.databind.JsonNode,
    ): String {
        if (shop == null) return "Unknown shop"
        if (topic == "shop/redact") {
            shops.forget(shop.id)
            sync.log(shop.id, shop.cityId, LogKind.PRIVACY, true, "Store data deleted at Shopify's request (48 hours after uninstall)")
            return "Store data deleted"
        }
        val customerId = json["customer"]?.get("id")?.asString()
        val action = if (topic == "customers/redact") "erase" else "send a copy of"
        sync.log(shop.id, shop.cityId, LogKind.PRIVACY, true, "Shopify asked us to $action a customer's data (customer $customerId)")
        val cityId = shop.cityId ?: return "Logged"
        inbox.raise(
            NewException(
                cityId = cityId,
                kind = ExceptionKind.SHOPIFY_SYNC,
                module = SHOPIFY_MODULE,
                referenceType = "ShopifyPrivacy",
                referenceId = "${shop.shopDomain}:$topic:$customerId",
                orderId = null,
                title = "Privacy request from ${shop.shopName ?: shop.shopDomain}",
                detail = "Shopify asked us to $action Shopify customer $customerId's data. Reply within 30 days.",
                dueAt = null,
                suggestedAction = "REVIEW",
                suggestedLabel = "Handle the privacy request",
                data = mapOf("shop" to shop.shopDomain, "topic" to topic, "customerId" to customerId),
            ),
        )
        return "Sent to ops"
    }
}
