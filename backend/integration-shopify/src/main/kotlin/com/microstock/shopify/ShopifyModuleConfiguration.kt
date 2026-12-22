// Spring wiring for the Shopify integration (module 9, backend side): migrations, technical properties and
// the endpoints the Shopify app calls without a user token. Talks to other modules only through their
// `api` packages.

package com.microstock.shopify

import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Technical settings of the Shopify integration. Business numbers (stock buffer, retries) are Business
 * settings, not these.
 *
 * @property apiSecret the Shopify app's client secret: SHP-01 checks every webhook's signature with it.
 *   Empty means every webhook is refused.
 * @property appSecret shared with apps/shopify-app, which sends it on every call to `/api/v1/shopify/app/...`.
 *   Empty means those calls are refused.
 * @property appUrl the Shopify app's public address (Shopify calls `{appUrl}/carrier/rates` for delivery rates)
 * @property apiVersion the Admin API version, e.g. `2026-10`
 * @property admin `fake` (in-process stand-in, the default) or `http` (the real Admin API)
 * @property trackingBaseUrl the Storefront, whose `/t/{token}` tracking page goes onto Shopify fulfilments
 * @property carrierName how the delivery rates and fulfilments are labelled in Shopify
 * @property installUrl the app's install link from the Shopify Partner dashboard, shown in the brand portal
 */
@ConfigurationProperties("microstock.shopify")
data class ShopifyProperties(
    /** The app's Client ID from the Dev Dashboard (not secret); needed with [apiSecret] to renew tokens. */
    val apiKey: String = "",
    val apiSecret: String = "",
    val appSecret: String = "",
    val appUrl: String = "http://localhost:3003",
    val apiVersion: String = "2026-10",
    val admin: String = "fake",
    val trackingBaseUrl: String = "http://localhost:3000",
    val carrierName: String = "Same-day delivery",
    val installUrl: String = "",
)

/** Registers the Shopify integration. */
@Configuration
@EnableConfigurationProperties(ShopifyProperties::class)
class ShopifyModuleConfiguration {
    /** The integration's tables, after every module whose IDs they hold. */
    @Bean
    fun shopifyMigrations() = ModuleMigrations(module = "shopify", order = 90)

    /**
     * The Shopify app calls these without a user token: each request carries the app secret instead, and
     * webhooks are also checked against Shopify's signature (SHP-01).
     */
    @Bean
    fun shopifyPublicEndpoints() = PublicEndpoints(module = "shopify", paths = listOf("/api/v1/shopify/app/**"))
}
