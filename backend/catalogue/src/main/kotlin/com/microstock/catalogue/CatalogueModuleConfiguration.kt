// Spring wiring for the catalogue module (module 2): migrations and public endpoints.

package com.microstock.catalogue

import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the catalogue module's migrations and its public endpoints. */
@Configuration
class CatalogueModuleConfiguration {
    /** Catalogue's own tables. */
    @Bean
    fun catalogueMigrations() = ModuleMigrations(module = "catalogue", order = 30)

    /** The public brand page (verified brands only), images and plan prices need no sign-in. */
    @Bean
    fun cataloguePublicEndpoints() =
        PublicEndpoints(
            module = "catalogue",
            paths = listOf("/api/v1/storefront/*", "/api/v1/catalogue/images/**", "/api/v1/plans"),
        )
}
