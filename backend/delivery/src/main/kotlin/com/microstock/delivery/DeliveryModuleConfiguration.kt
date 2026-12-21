// Spring wiring for the delivery module (module 6): migrations, the public webhook endpoints, the
// test carrier's properties. Talks to other modules only through their `api` packages.

package com.microstock.delivery

import com.microstock.delivery.infrastructure.FakeCarrierProperties
import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the delivery module. */
@Configuration
@EnableConfigurationProperties(FakeCarrierProperties::class)
class DeliveryModuleConfiguration {
    /** Delivery owns carriers, bookings, carrier events, proof of delivery and failed deliveries. */
    @Bean
    fun deliveryMigrations() = ModuleMigrations(module = "delivery", order = 70)

    /** DLV-03: carriers call their webhook without a user token; each adapter checks the signature. */
    @Bean
    fun deliveryPublicEndpoints() = PublicEndpoints(module = "delivery", paths = listOf("/api/v1/carriers/*/webhook"))
}
