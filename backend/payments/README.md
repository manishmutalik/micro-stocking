# Payments (module 7)

**Purpose:** collecting Storefront payments, refunds, and later brand payouts.

**Status:** build step 4 adds collection and refunds with a demo gateway. Razorpay and payouts
follow once the payment collector is decided (`TODO(decision: payment collector)` on
`payments.collector`).

## Data

| Table      | What                                                                     |
| ---------- | ------------------------------------------------------------------------ |
| `payments` | One payment per order: amount, gateway, status, method, refunded amount  |
| `refunds`  | Each refund with its reason (for example `ORD-07` late delivery)         |

## API

| Endpoint                                | Who        | Does                                                        |
| --------------------------------------- | ---------- | ----------------------------------------------------------- |
| `POST /api/v1/payments/{id}/demo-capture` | Storefront | Completes a demo payment (404 unless the demo gateway is on) |

Other modules use `PaymentsApi` (start, refund, cancel). A capture publishes `PaymentCaptured`;
orders listens for it. `microstock.payments.gateway` picks the gateway (default `demo`).

## Test

```bash
./gradlew :app:test --tests '*CheckoutIT'
```
