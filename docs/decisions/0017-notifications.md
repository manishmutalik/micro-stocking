# 0017. Notifications: one queue, fake providers until real ones are chosen

- Status: Accepted
- Date: 2026-12-21
- Rules: NTF-01 to NTF-04, IDN-01, OPS-01, OPS-02

## Context

Step 6 builds module 8: every message (WhatsApp, SMS, push, email) is sent from one place, in the
brand's name for customer messages. The handover names providers only as examples ("such as Gupshup
or Interakt", "MSG91 or similar"), gives no retry numbers, and lists one event (missed pack deadline)
that no module published yet.

## Decision

1. **Handlers queue, a job sends.** The event handler (`NotificationPlanner`) only adds `QUEUED` rows
   in its own transaction and swallows its own errors; `NotificationSender` sends due rows every few
   seconds, each in its own transaction. A provider outage can never hold back the order flow (NTF-04).
2. **One row per channel tried.** A failed WhatsApp message is marked `FAILED` and an SMS row is added
   at once, pointing back at it (`fallback_of`), filled in from the SMS template with the same values
   (NTF-02). Other failures retry after `notifications.retryMinutes` × tries, up to
   `notifications.maxAttempts` (seeded 3 and 2 minutes, my values; both Business settings).
3. **Templates live in the database** per message, channel (or any phone channel) and language, with a
   city override. Admins edit them in the ops console with a reason (OPS-01/02). The values each message
   can fill in are fixed in code (`MessageCatalog`), so an edit can never ask for a value the code
   doesn't give. Customer templates must start with `{{brandName}}` and may name the network only in the
   small print (NTF-01).
4. **Fake providers for now.** `FakeMessageChannel` serves WhatsApp, SMS and email: it logs (address
   masked) and keeps the last 500 messages in memory for tests. Real providers are a new
   `MessageChannel` each, once chosen. Push is not routed: the stockist app registers no device tokens
   yet.
5. **Sign-in codes go straight out by SMS** (identity's new `OtpMessenger` port, implemented here), are
   not retried (people ask for a new code), and are logged with the code hidden.
6. **Dispatch publishes `PackDeadlineMissed`** when its deadline job moves a part on, so the stockist gets
   the "Reminder" the handover lists. The customer's delay notice comes from `AssignmentFailed`, once per
   order ("if needed": only when nobody else could take the order).
7. **Ops alerts are emails** to active ops and admin staff of the city. The exceptions inbox stays the
   place where ops act; the email tells them to look.
8. **Customers reached about an order are keyed by the order** (ORD-06): no network-wide customer
   record is created for messaging, and customer messages are always in English until the Storefront
   asks for a language.

## Consequences

- Messages wait up to `microstock.notifications.sender-interval` (5 s) before going out.
- `StatementIssued` and `PayoutSent` are handled already; build step 8 must publish them with the
  payload in `backend/notifications/README.md`.
- Choosing providers (and registering WhatsApp templates and SMS DLT templates) is an open decision;
  `provider_template_id` on each template is where their IDs go.
- After a failed delivery the customer's link opens the tracking page, which can't reschedule yet:
  whether the customer pays a re-delivery fee (DLV-04) needs deciding first.
