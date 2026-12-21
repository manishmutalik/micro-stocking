# shared (module 0: shared foundations)

**Purpose:** the building blocks every module uses: money, typed IDs, the error model, the
transactional outbox, idempotency, the audit log, the Business settings service and JWT auth.
Business modules may use **only** `com.microstock.shared.api` (checked by `ModuleBoundariesTest`).

## Public API (`com.microstock.shared.api`)

| Package | What | Rules |
| --- | --- | --- |
| `money` | `Money` (integer paise), `BasisPoints` (percentages), Indian formatting | PAY-01 |
| `ids` | `BrandId`, `OrderId`, `StockistId`, ... over UUIDv7 | |
| `errors` | `ErrorCode`, `DomainException`, `NotFoundException`, `ValidationException`, `ApiError` | BRP-04 |
| `events` | `DomainEvent`, `EventOutbox`, `EventHandler`, `PublishedEvent` | |
| `idempotency` | `IdempotencyService` | DLV-03, PAY-06, SHP-01 |
| `exceptions` | `ExceptionsInbox`: problems that need a person, raised in the same transaction; `GET /api/v1/exceptions`, `POST /exceptions/{id}/resolve` (ops, reason required, audited as `OPERATIONS`) | OPS-01, OPS-03 |
| `geo` | `GeoPoint`, `AreaLocator`, `CityDirectory`, `GeoDistance` (haversine metres) | DSP-01 |
| `audit` | `AuditLog`, `AuditEntry`, `AuditCategory` | OPS-01, IDN-04 |
| `settings` | `SettingsService`, `SettingKey` (every Business setting), `SettingType` | OPS-01, OPS-02, ORD-05 |
| `auth` | `Role` (five roles), `AuthenticatedUser`, `CurrentUser`, `TokenIssuer` | IDN-03, OPS-02 |
| `time` | `TimeWindow` (e.g. the same-day window) | |
| `seed` | `SeedContributor`, `PunePilotSeed` fixed IDs, `SampleDocument` placeholder images | |
| `crypto` | `DocumentCipher` (AES-256-GCM, key from `microstock.documents.encryption-key`) | IDN-04 |
| `geo` | `GeoPoint`, `AreaLocator`, `CityDirectory` ports (implemented by dispatch) | |
| `web` | `PublicEndpoints`: paths a module serves without a token | |
| `modules` | `ModuleMigrations` | |

## Data it owns

| Table | What |
| --- | --- |
| `settings` | Business settings: one global row per key plus optional per-city rows. Seeded by `V2__seed_business_settings.sql` |
| `outbox_events` | Events waiting to be (or already) published |
| `processed_events` | Which consumer has handled which event |
| `idempotency_keys` | Claimed and completed idempotent calls with their stored result |
| `audit_log` | Append-only audit trail (a trigger rejects UPDATE and DELETE) |

## REST API

| Endpoint | Who | Does |
| --- | --- | --- |
| `GET /api/v1/settings?cityId=` | ops, admin | Lists every setting, its value and any open decision |
| `PUT /api/v1/settings/{key}` | admin | Changes a setting; needs a `reason`; audited; publishes `SettingChanged` |

## Events

Published: `SettingChanged` (key, city, old and new value, who). Consumed: none.

## Rules implemented

- **PAY-01** money is integer paise; percentages round half up (`Money.percentOf`).
- **OPS-01** settings changes need a reason and are written to the audit log with old and new values.
- **OPS-02** only admins change settings; admins can do everything ops can.
- **ORD-05** `SettingsService.snapshot()` captures the values an order is priced with.
- Open decisions (`support.autoReshipLimit`, `ops.writeOffApprovalLimit`, and
  `dispatch.planLeadMinutes`, which has no value in the handover) are seeded **unset**; `...OrNull`
  readers return null so features stay off until ops sets a value.

## Business settings

All keys from the handover's "Business settings" table are in `SettingKey` and seeded with their
starting values (money in paise, percentages in basis points). A test reads `docs/handover.md` and
fails if a key from its table is missing. Changing a value: ops console (step 2+) or
`PUT /api/v1/settings/{key}`.

## How to run its tests

```bash
cd backend
./gradlew :shared:test     # unit tests + Testcontainers (needs Docker)
```
