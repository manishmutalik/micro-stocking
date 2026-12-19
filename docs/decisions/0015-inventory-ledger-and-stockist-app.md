# 0015. Inventory ledger, receiving and the offline stockist app

- Status: Accepted
- Date: 2026-12-19
- Rules: INV-01 to INV-08, STK-01, STK-02, IDN-03

## Context

Step 3 makes stock accurate. Stock must never be edited directly (INV-01), two customers must not buy
the last unit (INV-04), and stockists work on cheap phones with patchy internet (STK-01).

## Decision

- **Ledger with a trigger.** `stock_movements` is append-only (a trigger refuses updates and deletes).
  An `AFTER INSERT` trigger applies each movement to `stock_batches.on_hand` and `reserved`, which carry
  `CHECK (>= 0)`. Application code can only add movements. A test compares batches with the ledger sum.
- **Locks.** Reservations lock the stockist's batch rows `FOR UPDATE`, ordered by id, in one transaction
  (INV-04). No Redis lock is needed at pilot scale.
- **In-process API.** Orders and dispatch call `InventoryApi` directly instead of over HTTP; events carry
  the results to other modules.
- **Carton labels.** Each carton gets a QR label `MS-` + 8 characters; the stockist app scans it, or the
  stockist types it.
- **Blind counts.** The count screen never shows the expected number (INV-08). Accuracy is unit-based:
  1 − (units off ÷ units expected), stored in basis points.
- **Offline-first stockist app.** Every receive and count is saved on the phone first (SQLite on phones,
  `localStorage` on web) and uploaded by a queue with an `Idempotency-Key`, retrying with back-off.
- **expo-camera** for QR scanning instead of `react-native-vision-camera`, because it works in Expo Go and
  in the browser, which keeps local development and testing simple.
- **Screen stack** in `App.tsx` instead of Expo Router until the pack and pick screens arrive (step 5).
- **Low-stock threshold** is a Business setting `inventory.lowStockUnits`, seeded at 10 (confirmed by
  Manish on 2026-12-19).
- **Shelf life at receiving** is its own Business setting, `shelfLife.minMonthsAtReceiving`, seeded at 3
  months (Manish, 2026-12-19). The handover used `shelfLife.minMonthsAtInbound` (12 months) for both
  CAT-01 and INV-02, which would let a product with a 12-month shelf life in only on the day it was made.
  CAT-01 keeps the 12-month product rule.

## Consequences

Stock numbers can be explained movement by movement, and a bug cannot quietly change them. The upload
queue means a receive can reach the server minutes after it happened; the server re-checks every rule
on upload. Photos are on the file system until S3 is set up (ADR 0014).
