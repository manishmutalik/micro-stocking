# dispatch (module 5: routing and dispatch)

**Purpose:** decide which stockist packs each order, plan delivery slots and trips, and manage cities
and areas.

**Status:** build step 5 done (ADR 0016).

## Data it owns

| Table | What |
| --- | --- |
| `cities`, `areas` | Cities and their areas (PostGIS polygon; `PLANNED`, `OPEN`, `PAUSED`) |
| `area_brand_commitments` | Orders a month each brand has committed to an area (DSP-07) |
| `stockist_availability` | Days, packing hours, orders per slot and leave, per stockist (K5) |
| `delivery_slots` | One row per city, date, window and kind (same day, express) with start and plan times |
| `assignments`, `assignment_lines` | Which stockist packs which part of an order, its status, pack deadline and DSP-01 score breakdown |
| `trips`, `trip_drops`, `trip_drop_parts` | Trips (one stockist, one drop area, one carrier) and their drops |

## Public API

| Endpoint | Who | Does |
| --- | --- | --- |
| `GET/PUT /api/v1/stockists/{id}/availability` | Stockist, ops | Availability (K5) |
| `GET /api/v1/stockists/{id}/pick-list?slot&date` | Stockist, ops | Orders to pack with batches; today and tomorrow when no date |
| `GET /api/v1/stockists/{id}/pickups?date` | Stockist, ops | Trips to hand over, with the QR text (K4) |
| `POST /api/v1/packs/{assignmentId}/scan` | Stockist | Checks a unit's batch against the hold (STK-03) |
| `POST /api/v1/packs/{assignmentId}/packed` | Stockist | Pack photo required (INV-01); safe to retry with `Idempotency-Key` (STK-01) |
| `POST /api/v1/packs/{assignmentId}/cant-fulfil` | Stockist | Hands the part to the next stockist (DSP-03) |
| `GET /api/v1/slots?cityId&date`, `GET /slots/{id}/trips`, `POST /slots/{id}/plan` | Ops | Dispatch board (O3) |
| `GET /api/v1/assignments/{orderId}`, `POST /assignments/{orderId}/override` | Ops | History with scores; move with a reason (OPS-01) |
| `GET /api/v1/dispatch/stockists?cityId` | Ops | Stockists who can take orders now |
| `GET/POST /api/v1/areas`, `PATCH /areas/{id}`, `POST /areas/{id}/commitments` | Ops | Areas; opening checked by DSP-07 |
| `GET /api/v1/cities` | Public | Cities with open areas |

`DispatchApi` (for orders and delivery): `planOrder`, `orderRescheduled`, `progress`, `tripsForOrder`,
`trip`, `carrierTripsLast7Days`, `tripBooked`, `tripStatusChanged`. `CarrierQuotes` is a port that
delivery implements. Also implements the shared geo ports `AreaLocator` and `CityDirectory`.

## Events

Publishes `StockistAssigned`, `AssignmentFailed`, `OrderPacked`, `TripPlanned`. Consumes `OrderPaid`,
`OrderCancelled` (orders) and `StockistSuspended` (identity).

## Rules

- `DSP-01` `StockistScoring`: distance, fair share and reliability, weights from settings.
- `DSP-02` `SplitPlanner`: fewest stockists, at most 3 parts, each line whole.
- `DSP-03` `Reassigner` and `DispatchJobs`: can't fulfil or a missed pack deadline moves the part on;
  with no one left it goes to the exceptions inbox.
- `DSP-04`, `DSP-05` `TripGrouping`, `TripService`: trips per stockist and drop area, multi-drop only
  with a carrier that supports it; planned at slot start minus `dispatch.planLeadMinutes`.
- `DSP-06` `CarrierShare`: cheapest carrier within `carrier.maxSharePct` over 7 days.
- `DSP-07` `AreaOpening`, `AreaService`: an area opens only with enough committed brands and a stockist.

## Settings used

`dispatch.planLeadMinutes`, `dispatch.weightDistancePct`, `dispatch.weightFairSharePct`,
`dispatch.weightReliabilityPct`, `dispatch.defaultMaxOrdersPerSlot`, `carrier.maxSharePct`,
`area.openMinBrands`, `area.openMinOrdersPerBrandMonth`. The job interval is
`microstock.dispatch.job-interval` (technical, application.yml).

## Tests

`DispatchRulesTest` (unit, every DSP rule including the 300-order fair-share check), and in
`backend/app`: `MilestoneStep5IT` (paid → assigned → packed → booked → picked up → delivered) and
`DispatchIT` (reassignment, override, suspension, webhooks, failures, inbox, areas, availability).
