# 0010. Seed data lives in the module that owns it, so step 1 adds skeletons

- Status: Accepted
- Date: 2026-12-16

## Context

Step 1's acceptance needs seed data (1 city, 1 area, 3 stockists, 3 brands, 20 SKUs), but those
tables belong to dispatch (cities, areas), identity (stockist profiles) and catalogue (brands, SKUs),
which are built in later steps. Putting them in `shared` would break module ownership.

## Decision

- Step 1 creates the `identity`, `catalogue` and `dispatch` Gradle modules with **only** their first
  tables (columns taken from the handover) and a `SeedContributor` each. No APIs, events or rules yet.
- Seed rows use fixed IDs from `PunePilotSeed` (shared) so modules can refer to each other's seed rows
  without reading each other's tables. Seeding is idempotent and runs on startup when
  `microstock.seed.enabled=true` (the `local` profile).
- Seed brands and SKUs are fictional and comply with CAT-01 (checked against the setting at seed time).
  Seed stockists are `APPROVED` and the seed area is `OPEN` so later steps have usable local data;
  real records go through IDN-02 and DSP-07.

## Consequences

Steps 2 and 5 extend these modules with new migrations (V2, V3, ...) rather than creating them.
