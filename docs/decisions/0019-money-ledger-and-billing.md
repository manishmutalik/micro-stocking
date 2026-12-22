# 0019. Money: one double-entry ledger, weekly statements, and switches for the two open tax decisions

- Status: Accepted
- Date: 2026-12-22
- Rules: PAY-01 to PAY-07, RPT-01, OPS-01

## Context

Step 8 closes the money loop: brand statements, plan billing, stockist earnings and payouts. Two things
are not decided: who collects Storefront payments (PAY-07), and whether the network is a GST e-commerce
operator. Manish asked for both to be built as switches (2026-12-22). No payment provider keys exist yet.

## Decision

1. **One ledger.** Every money movement is a balanced transaction in `ledger_transactions` and
   `ledger_entries`; a database trigger refuses unbalanced, edited or deleted ones (PAY-01). Each
   transaction has a unique key, so a repeated event books nothing twice. Statements and earnings are
   read from the ledger. Taxes have their own accounts.
2. **The two switches are Business settings** that only an admin changes, with a reason, on the ops
   console's Finance page:
   - `payments.storefrontCollector`: `NETWORK` (default: we collect and pay brands weekly) or `BRAND`
     (the brand collects and we invoice our fees). The choice is stored on each payment, so a change
     affects new orders only.
   - `gst.ecommerceOperator`: `OFF` (default) or `ON`, which keeps back tax collected at source at
     `gst.tcsPct` and books it to its own account. `gst.onFeesPct` (unset) adds GST to our own fees.
3. **An order is booked when it is delivered**, in the brand's open week. A refund after a week has
   closed goes to the next statement, so an issued statement never changes.
4. **Weeks run Monday to Sunday.** An hourly job closes finished weeks. The payout is due
   `billing.payoutDelayDays` (2) after the week ends. Each statement with fees gets an invoice number
   that restarts each financial year (`MS/26-27/000001`).
5. **Below zero.** When we collect, a negative balance is carried to the next statement. Otherwise the
   statement is an invoice the brand pays, and ops mark it as received.
6. **Plan fees and storage.** Storefront's first month is free, then the fee is charged by the day for a
   part month; Fulfil is charged from verification day. Plan changes start on the 1st. Storage is
   charged for the units held at month end by the days they were held, in the week the month ends.
7. **Stockist pay** is monthly: retainer (by the day in the joining month), fee per packed order,
   accuracy bonus, storage, and a top-up to the guarantee, less TDS in whole rupees. The bonus needs a
   stock count in that month. A payout run freezes the month (RPT-01).
8. **Payouts go out only when an admin runs them**, with a reason. Runs are safe to repeat; failed
   payouts are tried again in the next run. `DemoPayoutGateway` moves no real money.
9. **Payments does not depend on orders.** It declares the port `OrderBillingSource`, which orders
   implements.

## Consequences

- To go live: decide the collector, get the accountant's answers, get provider keys, then add the real
  gateway with its webhook and the daily reconciliation (PAY-06). Neither exists yet.
- TCS is worked out on everything collected less refunds, because products have no GST rate yet. The
  accountant must confirm the base and the rate before the switch is turned on.
- Choices made here that the handover does not spell out are listed in `docs/open-decisions.md`.
