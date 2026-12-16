// Spring wiring for the identity module (module 1). Step 1: stockist profiles table plus seed data.

package com.microstock.identity

import com.microstock.shared.api.modules.ModuleMigrations
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the identity module's migrations. */
@Configuration
class IdentityModuleConfiguration {
    /** Identity's own tables. */
    @Bean
    fun identityMigrations() = ModuleMigrations(module = "identity", order = 20)
}
