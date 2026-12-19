// Spring wiring for the inventory module (module 3): its migrations.

package com.microstock.inventory

import com.microstock.shared.api.modules.ModuleMigrations
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the inventory module's migrations. Inventory has no public (signed-out) endpoints. */
@Configuration
class InventoryModuleConfiguration {
    /** Inventory's own tables, after identity and catalogue whose IDs they refer to. */
    @Bean
    fun inventoryMigrations() = ModuleMigrations(module = "inventory", order = 40)
}
