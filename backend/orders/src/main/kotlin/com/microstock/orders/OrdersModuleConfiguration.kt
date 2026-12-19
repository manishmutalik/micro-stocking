// Spring wiring for the orders module (module 4): its migrations and signed-out endpoints.

package com.microstock.orders

import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the orders module's migrations and public endpoints. */
@Configuration
class OrdersModuleConfiguration {
    /** Orders' own tables, after catalogue and inventory whose IDs they refer to. */
    @Bean
    fun ordersMigrations() = ModuleMigrations(module = "orders", order = 50)

    /**
     * Customers never sign in to browse or fill a cart (module 10): carts are addressed by their
     * unguessable ID, which only the customer's browser holds. The tracking page works from its
     * signed link (STF-05). Checkout needs a customer phone OTP token.
     */
    @Bean
    fun ordersPublicEndpoints() =
        PublicEndpoints(
            module = "orders",
            paths = listOf("/api/v1/storefront/*/cart", "/api/v1/carts/*", "/api/v1/carts/*/quote", "/api/v1/tracking/**"),
        )
}
