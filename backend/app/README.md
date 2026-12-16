# app (backend entry point)

**Purpose:** the single Spring Boot application that wires every module, HTTP security and
configuration. It owns no business tables.

## What lives here

| Piece | What |
| --- | --- |
| `MicrostockApplication` | Starts the backend; scans `com.microstock` so every module on the classpath is wired in |
| `security/SecurityConfiguration` | Stateless JWT auth, role mapping (`roles` claim → `ROLE_*`), admin implies ops (OPS-02), 401/403 in the shared error format |
| `security/DevTokenController` | `POST /dev/tokens` mints a token for any role. Only when `microstock.dev.token-endpoint-enabled=true` (the `local` profile) |
| `seed/SeedRunner` | Runs every module's `SeedContributor` on startup when `microstock.seed.enabled=true` |
| `system/SystemStatusController` | `GET /api/v1/system/status`: `UP` plus seed counts; used by the app shells |
| `OpenApiConfiguration` | API title and bearer security for the generated spec |

## Public endpoints

`/api/v1/system/status`, `/actuator/health`, `/v3/api-docs`, `/swagger-ui.html`. Everything else
needs a bearer token.

## Configuration

`application.yml` holds only technical settings (database, Redis, token lifetime, relay interval).
Business numbers live in the `settings` table. The `local` profile (`application-local.yml`) adds a
local-only JWT key, seeding and the dev token endpoint.

| Variable | Default |
| --- | --- |
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | `jdbc:postgresql://localhost:5432/microstock`, `microstock`, `microstock` |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` |
| `MICROSTOCK_AUTH_JWT_SECRET` | required outside `local` (at least 32 bytes) |

## Tests

```bash
cd backend
./gradlew :app:test
```

- `SecurityAndErrorsIT`: 401/403 in the shared error format, roles on the settings API (OPS-01, OPS-02, IDN-03)
- `FoundationsIT`: seed counts, `city_id` on every table, health, OpenAPI export to `packages/api-client/openapi.json`
- `ModuleBoundariesTest`: modules only use each other's `api` packages
