# notifications (module 8: notifications)

**Purpose:** every message the network sends (WhatsApp, SMS, push, email) goes out from here, in the
brand's name for customer messages. Other modules publish events; this module decides who to tell and
how.

**Status:** build step 6 done (ADR 0017). Providers are fakes until they are chosen
(`TODO(decision: WhatsApp, SMS and email providers)`).

## Data it owns

| Table | What |
| --- | --- |
| `notification_templates` | Text per message, channel (`NULL` = WhatsApp and SMS) and language (`en`, `hi`, `mr`); a city row overrides the network-wide one; `provider_template_id` for approved WhatsApp / DLT SMS templates |
| `notifications` | Every message on every channel tried: recipient, address, text as sent, status (`QUEUED`, `SENT`, `FAILED`, `SKIPPED`), tries, provider and its message ID, error, `fallback_of` |
| `notification_preferences` | A brand team member's or stockist's WhatsApp/SMS choices (and a brand member's language) |

## How a message travels

1. An event arrives. `NotificationPlanner` works out the recipients (customer from orders, brand team
   and stockist from identity, ops staff from identity) and queues one row per recipient
   (`NotificationQueue`), on their first channel, in their language, with the text filled in.
2. `NotificationSender` (every `microstock.notifications.sender-interval`, 5 s) sends due rows through
   the `MessageChannel` for their channel.
3. WhatsApp fails → the row is `FAILED` and an SMS row replaces it at once (NTF-02). Any other failure
   is retried later (NTF-04); after `notifications.maxAttempts` tries it is `FAILED` and ops can send it
   again from the ops console.

| Event | Customer | Brand | Stockist | Ops (email) |
| --- | --- | --- | --- | --- |
| `OrderPaid` | Confirmation with tracking link | New order | | |
| `StockistAssigned` | | | Pick request with pack deadline | |
| `DeliveryStatusChanged` (`PICKED_UP` or `OUT_FOR_DELIVERY`, once per trip) | On its way, tracking link | | | |
| `DeliveryFailed` | What happens next (tracking link) | Notice | | Delivery failed |
| `LowStock` | | Restock alert | | Rebalance hint |
| `BatchNearExpiry` | | Pull-back alert | Set aside | Near expiry |
| `AssignmentFailed` | Delay notice (once per order) | | | Order needs a stockist |
| `PackDeadlineMissed` (dispatch, new in step 6) | | | Reminder | |
| `StatementIssued`, `PayoutSent` (published from step 8) | | Statement | Earnings | |

Sign-in codes (IDN-01) are sent straight away by SMS through `OtpNotifier`, which implements identity's
`OtpMessenger`. They are not retried, and the log keeps the text with the code hidden.

### Payloads expected from build step 8

- `StatementIssued`: `brandId`, `period` (as shown, e.g. `Dec 2026`), `totalPaise`.
- `PayoutSent`: `stockistId`, `period`, `amountPaise`.

## Public API

| Endpoint | Who | Does |
| --- | --- | --- |
| `GET /api/v1/notifications?cityId&orderId&status&audience&limit` | Ops | The message log (addresses masked) with counts for the last 24 h |
| `GET /api/v1/notifications/orders/{orderId}` | Ops | An order's messages, oldest first |
| `POST /api/v1/notifications/{id}/retry` | Ops | Queues a failed message again (not sign-in codes) |
| `GET /api/v1/notifications/templates` | Ops | Every template with the values it may use |
| `PUT /api/v1/notifications/templates/{id}` | Admin | Edits a template, with a reason (OPS-01/02, audited) |
| `GET`/`PUT /api/v1/notifications/preferences/me` | Brand user, stockist | Own WhatsApp/SMS choices (one must stay on) |

Implements `identity.api.OtpMessenger`. Reads `identity.api.IdentityApi` (contacts),
`orders.api.OrdersApi` (order facts), `catalogue.api.CatalogueApi`, `dispatch.api.DispatchApi` (pack
deadlines) and the shared geo ports.

## Events

Publishes none. Consumes the events in the table above.

## Rules

- `NTF-01` `SenderRules`, `TemplateRules.checkEdit`: customer messages carry the brand's name as sender
  and first words; the network's name only in the small print.
- `NTF-02` `ChannelChoice.chain`, `FallbackRules`, `NotificationSendSteps`: WhatsApp first, SMS if it
  fails; every send is a row with its outcome.
- `NTF-03` `LanguageRules`, `JdbcTemplates.resolve`: English, Hindi and Marathi templates; stockists get
  their profile language; a missing translation falls back to English.
- `NTF-04` `NotificationPlanner.handle` (queues only, never throws), `RetryRules`: sends are queued and
  retried.

## Settings

`notifications.maxAttempts` (3) and `notifications.retryMinutes` (2) are Business settings. Technical
properties under `microstock.notifications`: `sender-interval`, `network-name`, `links.*` (app
addresses for links), `fake.failing-channels` (make a fake provider fail, to try NTF-02 by hand).

## Tests

`NotificationRulesTest` (NTF-01 to NTF-04, the renderer and the seeded templates), and
`MilestoneStep6IT` in `backend/app` (each event produces its messages with the fake channels; WhatsApp
falling back to SMS; an outage, retries and "send again"; sign-in codes; template edits; preferences).
