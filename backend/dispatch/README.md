# dispatch (module 5: routing and dispatch)

**Purpose:** decide which stockist packs each order, group orders into trips, and manage cities and
areas.

**Status:** skeleton from build step 1. It owns two tables and seeds one city and one area. The rest
of the module (availability, assignments, trips, events, DSP-01 to DSP-07) is built in step 5.

## Data it owns (so far)

| Table | What |
| --- | --- |
| `cities` | Name, state, time zone (`city_id` equals `id`) |
| `areas` | Name, status (`PLANNED`, `OPEN`, `PAUSED`), boundary as a PostGIS polygon |

## Seed data

Pune (`PunePilotSeed.CITY_PUNE`) and one area, Baner (`PunePilotSeed.AREA_BANER`), as a rough
rectangle for local testing. It is seeded `OPEN` so later steps can place local orders; real areas
open only under DSP-07.

## Public API, events, rules

None yet (step 5).

## Tests

Covered by `backend/app` integration tests (`FoundationsIT`, including "seed stockists sit inside the
seed area polygon").
