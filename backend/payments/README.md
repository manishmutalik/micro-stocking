# Payments (module 7)

**Purpose:** collecting Storefront payments, refunds, the money ledger, brand statements and plan
billing, stockist earnings, and payouts (ADR [0019](../../docs/decisions/0019-money-ledger-and-billing.md)).

**Status:** built (steps 4 and 8) with demo gateways that move no real money. A real provider, its
webhook and daily reconciliation (PAY-06) wait for the collector decision and provider keys.

## Data

| Table | What |
| --- | --- |
| `payments`, `refunds` | One payment per order with who collected it; each refund with its reason and who bears it |
| `ledger_transactions`, `ledger_entries` | The double-entry ledger; a trigger refuses unbalanced, changed or deleted rows (PAY-01) |
| `brand_accounts`, `plan_subscriptions` | How far each brand is billed; plan periods |
| `brand_statements`, `brand_invoices`, `invoice_counters` | Closed weeks and their fee invoices |
| `stockist_earnings` | A stockist's month, frozen when it is paid (RPT-01) |
| `payout_runs`, `payouts` | Each run and each payout in it |

## API

| Endpoint (`/api/v1`) | Who | Does |
| --- | --- | --- |
| `POST /payments/{id}/demo-capture` | Storefront | Completes a demo payment (404 unless the demo gateway is on) |
| `GET /brands/{id}/statements`, `/statements/{statementId}` | the brand, ops | Plan, this week so far, weekly statements; one with its orders and invoice |
| `GET /stockists/{id}/earnings?month=` | the stockist, ops | A month's pay, line by line |
| `GET /finance?cityId=`, `/finance/stockist-earnings?cityId=&month=` | Ops | Statements, payout runs, ledger balances; every stockist's month |
| `POST /payouts/run` | Admin | Sends due payouts, with a reason |
| `POST /statements/{id}/received` | Ops | Marks an invoice as paid by the brand, with a reason |
| `POST /payments/{orderId}/refund` | Ops | Refunds all or part of an order, with a reason |

Other modules use `PaymentsApi`. Orders implements `OrderBillingSource`, so payments never depends on orders.

## Settings

| Setting | Start | What |
| --- | --- | --- |
| `payments.storefrontCollector` | `NETWORK` | Who collects Storefront payments; applies to new orders |
| `gst.ecommerceOperator`, `gst.tcsPct` | `OFF`, 0.5 % | Tax collected at source |
| `gst.onFeesPct` | unset | GST on our own fees |
| `billing.payoutDelayDays` | 2 | Days from the week's end to the payout |

Properties: `microstock.payments.gateway` and `payout-gateway` (both `demo`), `statement-interval` (`1h`)
and `statement-initial-delay` (`2m`).

## Events

Publishes `PaymentCaptured`, `StatementIssued` and `PayoutSent`. Books orders and refunds from order events
(`BillingEventsHandler`); `StatementJob` closes finished weeks.

## Test

```bash
./gradlew :payments:test
./gradlew :app:test --tests '*MilestoneStep8IT' --tests '*CheckoutIT'
```

`MilestoneStep8IT` runs November 2026 end to end and compares statements and payouts with hand-worked figures.
