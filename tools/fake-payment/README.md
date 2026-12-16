# Fake payment gateway

A local stand-in for a payment gateway so payments (Module 7) can be built and tested without real
money. It runs in `docker compose` on port **4020**. It is deliberately generic: who collects
Storefront payments is an open decision (PAY-07), so the backend's `PaymentGateway` interface must
work with either mode.

| Endpoint                        | Does                                                                                         |
| ------------------------------- | -------------------------------------------------------------------------------------------- |
| `GET /health`                   | Liveness                                                                                     |
| `POST /v1/orders`               | Create a gateway order `{ amountPaise, receipt }`; **requires `Idempotency-Key`**            |
| `POST /v1/orders/:id/pay`       | Simulate the customer paying: `{ method: "upi" \| "card", outcome: "success" \| "failure" }` |
| `GET /v1/payments/:id`          | Payment details                                                                              |
| `POST /v1/payments/:id/refunds` | Refund `{ amountPaise }` (defaults to the rest); **requires `Idempotency-Key`**              |

Prepaid only (ORD-02): there is no cash-on-delivery method. Amounts must be whole paise (PAY-01).

Webhooks (`payment.captured`, `payment.failed`, `refund.processed`) go to
`FAKE_PAYMENT_WEBHOOK_URL`, signed with `x-fake-signature` (hex HMAC-SHA256 of the raw body using
`FAKE_PAYMENT_WEBHOOK_SECRET`) and carrying `x-fake-event-id` for de-duplication (PAY-06).

```bash
pnpm --filter @microstock/fake-payment dev    # http://localhost:4020
pnpm --filter @microstock/fake-payment test
```
