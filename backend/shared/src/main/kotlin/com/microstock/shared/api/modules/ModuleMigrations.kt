// Declares a module's database migrations. Module: shared (module 0).
// See docs/decisions/0008-migrations-per-module.md.

package com.microstock.shared.api.modules

/**
 * Each module registers one of these as a Spring bean. Its Flyway scripts live in
 * `src/main/resources/db/migration/<module>` and its history in `flyway_history_<module>`, so
 * modules never share migration version numbers and can later move to their own database.
 *
 * @property module the module name, lower-case with no dashes, e.g. `catalogue`
 * @property order lower runs first; `shared` is 0 because it creates extensions others need
 */
data class ModuleMigrations(
    val module: String,
    val order: Int,
)
