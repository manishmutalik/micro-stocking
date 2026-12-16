// Spring wiring for the dispatch module (module 5). Step 1: cities and areas tables plus seed data.

package com.microstock.dispatch

import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the dispatch module's migrations. */
@Configuration
class DispatchModuleConfiguration {
    /** Dispatch owns `cities` and `areas`, which other modules' seed rows refer to, so it runs early. */
    @Bean
    fun dispatchMigrations() = ModuleMigrations(module = "dispatch", order = 10)

    /** The city and area list is public: brand sign-up and stockist applications need it before sign-in. */
    @Bean
    fun dispatchPublicEndpoints() = PublicEndpoints(module = "dispatch", paths = listOf("/api/v1/cities"))
}
