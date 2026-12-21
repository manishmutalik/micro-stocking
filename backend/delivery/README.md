# delivery (module 6: delivery)

**Purpose:** carriers, bookings, carrier webhooks, proof of delivery and failed deliveries. One
`CarrierAdapter` per carrier; nothing else in the system calls a carrier.

**Status:** build step 5 done (ADR 0016). Real carrier APIs wait on access (DLV-05).

## Data it owns

| Table | What |
| --- | --- |
| `carriers` | Per city: code, name, `MANUAL` or `API`, multi-drop support, enabled |
| `carrier_bookings` | One live booking per trip; failed attempts kept for the record |
| `carrier_events` | Raw webhooks, unique per carrier and event ID (DLV-03) |
| `proof_of_delivery` | Rider photo and OTP check per order (DLV-02) |
| `failed_deliveries` | Cause, who pays, cost, resolution (DLV-04) |

## Adapters

- `FakeCarrierAdapter` (`fake`, "Test carrier"): quotes by distance and drops (`microstock.delivery.fake.*`),
  idempotent bookings, HMAC-signed webhooks (`X-Fake-Signature`, secret
  `MICROSTOCK_FAKE_CARRIER_SECRET`). Ops can drive it from the dispatch board.
- `ManualCarrierAdapter` for Porter, Borzo and Shadowfax: ops book in the carrier's app and type the
  booking ID and price. `TODO(decision: which carriers grant API access, and when)`.
- `CarrierAdapterContractTest` is the contract every adapter passes; add a subclass for a new one.

## Public API

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /api/v1/carriers/{code}/webhook` | Carrier (signed) | Status updates; repeats answer `DUPLICATE` |
| `GET /api/v1/carriers?cityId` | Ops | Carriers of a city |
| `POST /api/v1/carriers/fake/simulate` | Ops | Makes the test carrier send a webhook |
| `POST /api/v1/trips/{id}/book` | Ops | Books a trip (manual carriers need the booking ID) |
| `GET /api/v1/trips/{id}/booking` | Signed in | The trip's booking |
| `POST /api/v1/trips/{id}/handover` | Stockist | Handover photo; the order is picked up |
| `POST /api/v1/failed-deliveries/{id}/resolve` | Ops | Confirms the cause (who pays) with a note |

Implements `dispatch.api.CarrierQuotes`.

## Events

Publishes `TripBooked`, `DeliveryStatusChanged`, `DeliveryFailed`. Consumes `TripPlanned` (books it
automatically when its carrier takes API bookings) and `OrderCancelled` (cancels a booking not yet
picked up).

## Rules

- `DLV-01` `BookingAttempts`, `BookingService.autoBook`: the planned carrier, then other API carriers
  cheapest first within the share cap.
- `DLV-02` `ProofRules`: a rider photo always; the customer's OTP above `delivery.otpRequiredAbove`.
- `DLV-03` webhooks are verified by the adapter and stored once per event ID.
- `DLV-04` `FailureCause` decides who pays; every failure goes to the exceptions inbox.
- `DLV-05` manual booking through the adapter until API access.

## Tests

`DeliveryRulesTest`, `CarrierAdapterContractTest` (fake and manual), and `DispatchIT`,
`MilestoneStep5IT` in `backend/app`.
