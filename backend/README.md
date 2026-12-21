# Backend

Kotlin + Spring Boot modular monolith (decision [0001](../docs/decisions/0001-modular-monolith.md)).

| Gradle project | Module | Status |
| --- | --- | --- |
| [`shared`](shared/README.md) | 0: money, IDs, errors, outbox, idempotency, audit, settings, auth | Built (step 1) |
| [`app`](app/README.md) | Entry point: wiring, security, seed runner, status endpoint | Built (step 1) |
| [`identity`](identity/README.md) | 1: identity and access | Built (step 2) |
| [`catalogue`](catalogue/README.md) | 2: brands and products | Built (step 2) |
| [`inventory`](inventory/README.md) | 3: stock ledger | Built (step 3) |
| [`orders`](orders/README.md) | 4: orders and checkout | Built (step 4) |
| [`payments`](payments/README.md) | 7: payments | Collection and refunds (step 4); billing and payouts in step 8 |
| [`dispatch`](dispatch/README.md) | 5: routing and dispatch | Built (step 5) |
| [`delivery`](delivery/README.md) | 6: delivery (carrier adapters) | Built (step 5) |
| [`notifications`](notifications/README.md) | 8: notifications | Built (step 6) |

Other modules (integration-shopify, reporting) are added as Gradle projects in their build step.

## Commands

```bash
./gradlew test                    # all tests; integration tests use Testcontainers (Docker required)
./gradlew ktlintCheck detekt      # lint
./gradlew ktlintFormat            # fix formatting
./gradlew :app:bootRun --args='--spring.profiles.active=local'   # run against docker compose services
```

Running `./gradlew :app:test` also refreshes `packages/api-client/openapi.json`; then run
`pnpm api:generate` at the repo root to regenerate the TypeScript client.

## Conventions

- Package per module: `com.microstock.<module>` with `api`, `domain`, `application`,
  `infrastructure`, `web`.
- Every file starts with a header comment naming its module and rule IDs; every public class and
  function has KDoc.
- No business numbers in code: read them from `SettingsService` (see `shared/README.md`).
- SQL with `JdbcClient`; pass `id.value` for typed IDs; money columns are `bigint ..._paise`.
