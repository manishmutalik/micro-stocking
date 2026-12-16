# 0008. Flyway per module with its own history table

- Status: Accepted
- Date: 2026-12-16

## Decision

- Each module keeps its migrations in `src/main/resources/db/migration/<module>/` and registers a
  `ModuleMigrations(module, order)` bean.
- `ModuleMigrator` runs Flyway once per module at startup, in `order`, with history table
  `flyway_history_<module>`. Spring Boot's own Flyway auto-run is switched off.
- `shared` runs first (order 0) because it creates the PostGIS extension. Modules whose IDs are
  referenced by other modules' seed data run earlier (dispatch 10, identity 20, catalogue 30).

## Consequences

Modules never collide on version numbers and can move to their own database later. Cross-module
foreign keys are not possible by design (see 0001).
