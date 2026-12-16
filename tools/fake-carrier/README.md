# Fake carrier

A local stand-in for third-party carriers (Porter, Borzo, Shadowfax) so delivery (Module 6) can be
built and tested before any carrier grants API access (DLV-05). It runs in `docker compose` on
port **4010**. The backend's fake `CarrierAdapter` (build step 5) talks to it and must pass the same
contract tests as every real adapter.

| Endpoint                        | Does                                                                                                         |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------ |
| `GET /health`                   | Liveness                                                                                                     |
| `POST /v1/quotes`               | Price and ETA for `{ drops: [...] }`                                                                         |
| `POST /v1/bookings`             | Book a trip; **requires `Idempotency-Key`**; same key returns the same booking                               |
| `GET /v1/bookings/:id`          | Booking with its status history                                                                              |
| `POST /v1/bookings/:id/cancel`  | Cancel a booking that hasn't been picked up                                                                  |
| `POST /v1/bookings/:id/advance` | Move to the next status (`PICKED_UP` → `OUT_FOR_DELIVERY` → `DELIVERED`); `?to=FAILED` for a failed delivery |

Every status change sends a webhook to `FAKE_CARRIER_WEBHOOK_URL` with:

- `x-fake-event-id`: unique event ID (for de-duplication, DLV-03)
- `x-fake-signature`: hex HMAC-SHA256 of the raw body with `FAKE_CARRIER_WEBHOOK_SECRET`

Prices (`FAKE_CARRIER_BASE_PRICE_PAISE`, `FAKE_CARRIER_PER_DROP_PAISE`) are the fake carrier's own
prices, not Business settings.

```bash
pnpm --filter @microstock/fake-carrier dev    # http://localhost:4010
pnpm --filter @microstock/fake-carrier test
```
