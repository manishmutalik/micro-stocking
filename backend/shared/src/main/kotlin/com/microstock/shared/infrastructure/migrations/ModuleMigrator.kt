// Runs each module's Flyway migrations with its own history table. Module: shared (module 0).
// See docs/decisions/0008-migrations-per-module.md.

package com.microstock.shared.infrastructure.migrations

import com.microstock.shared.api.modules.ModuleMigrations
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.stereotype.Component
import javax.sql.DataSource

/** Migrates every registered module at startup, in [ModuleMigrations.order]. */
@Component
class ModuleMigrator(
    private val dataSource: DataSource,
    private val modules: List<ModuleMigrations>,
) : InitializingBean {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun afterPropertiesSet() {
        modules.sortedBy { it.order }.forEach(::migrate)
    }

    private fun migrate(module: ModuleMigrations) {
        val result =
            Flyway
                .configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/${module.module}")
                .table("flyway_history_${module.module}")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate()
        log.info("Migrated module {}: {} migration(s) applied", module.module, result.migrationsExecuted)
    }
}
