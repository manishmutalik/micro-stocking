# 0009. `city_id` on every table, enforced by a test

- Status: Accepted
- Date: 2026-12-16

## Decision

- Every table has a `city_id uuid` column so data and routing can later be split by city.
- Business records always have a city (`NOT NULL`). Network-wide technical rows (global settings,
  outbox events and idempotency keys not tied to a city) store `NULL`.
- `cities.city_id` equals `cities.id` (checked by a constraint).
- `FoundationsIT` fails if any table other than Flyway history and PostGIS's `spatial_ref_sys` lacks
  the column.
