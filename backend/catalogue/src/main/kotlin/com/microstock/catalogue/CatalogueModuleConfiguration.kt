// Spring wiring for the catalogue module (module 2). Step 1: brands and SKUs tables plus seed data.

package com.microstock.catalogue

import com.microstock.shared.api.modules.ModuleMigrations
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the catalogue module's migrations. */
@Configuration
class CatalogueModuleConfiguration {
    /** Catalogue's own tables. */
    @Bean
    fun catalogueMigrations() = ModuleMigrations(module = "catalogue", order = 30)
}
