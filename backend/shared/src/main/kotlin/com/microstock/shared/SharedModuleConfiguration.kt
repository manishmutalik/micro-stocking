// Spring wiring for the shared module. Module: shared (module 0).

package com.microstock.shared

import com.microstock.shared.api.modules.ModuleMigrations
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.transaction.annotation.EnableTransactionManagement
import java.time.Clock

/** Registers the shared module's beans, its migrations and the outbox relay schedule. */
@Configuration
@EnableScheduling
@EnableTransactionManagement
@EnableConfigurationProperties(SharedProperties::class)
class SharedModuleConfiguration {
    /** The shared module's own tables; runs first because it creates the PostGIS extension. */
    @Bean
    fun sharedMigrations() = ModuleMigrations(module = "shared", order = 0)

    /** The clock used for timestamps; tests replace it to control time. */
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()
}
