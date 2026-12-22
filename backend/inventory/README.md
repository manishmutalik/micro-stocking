# inventory (module 3: stock)

**Purpose:** what stock is where, by batch and expiry. Receiving stock a brand sends, holding stock
for checkouts, picking, stock counts, transfers between stockists, return requests and stock alerts.

**Status:** built in step 3. Step 5: one reservation per order per stockist (a split order has several), `moveReservation` for reassignment, `reservationsForOrder`, `latestCountAccuracyBps` (DSP-01 reliability) and `photoAttachable` (pack and handover photos); receiving and count differences go to the exceptions inbox as stock mismatches.

## Data it owns

| Table | What |
| --- | --- |
| `stock_batches` | One row per stockist, SKU, batch and expiry. `on_hand` and `reserved` are kept by a database trigger from `stock_movements` and are never written directly (INV-01) |
| `stock_movements` | Append-only ledger: inbound, reserve, release, pick, return, write-off, count adjustment, transfer out/in. Who, when, why, photo, and what it refers to. Updates and deletes are refused by a trigger |
| `inbound_notes`, `inbound_cartons` | A delivery a brand plans to one stockist, one row per carton with its QR label code (`MS-` + 8 characters) |
| `reservations`, `reservation_lines` | Stock held for one order, by batch |
| `stock_counts`, `stock_count_lines` | Monthly or surprise counts, with the accuracy score |
| `return_requests` | A brand asking for a batch back |
| `low_stock_alerts` | Open LowStock alerts, so each is raised once |

Shelf photos go to `PhotoStorage`; the file-system implementation is used until S3 is set up
(`TODO(infra)`, ADR 0014).

## REST API

| Endpoint | Who | Does |
| --- | --- | --- |
| `GET /api/v1/brands/{id}/inbound-split?skuId=&units=&unitsPerCarton=` | the brand | Suggests how to split stock across assignable stockists |
| `POST /api/v1/inbound-notes` | the brand | Plans a delivery to one stockist; checks INV-02 up front |
| `GET /api/v1/brands/{id}/inbound-notes`, `GET /api/v1/stockists/{id}/inbound-notes`, `GET /api/v1/inbound-notes/{id}` | the brand, the stockist, ops | Deliveries |
| `POST /api/v1/inbound-notes/{id}/receive` | the stockist (idempotent) | Records what arrived, carton by carton, with a shelf photo |
| `POST /api/v1/inbound-notes/{id}/cancel` | the brand, ops | Cancels a delivery not yet received |
| `GET /api/v1/brands/{id}/stock` | the brand, ops | Stock by SKU, area, stockist and batch, straight from the ledger |
| `POST /api/v1/stock-photos`, `GET /api/v1/stock-photos/**` | stockist, ops | Shelf photos |
| `POST /api/v1/transfers` | ops | Moves a batch between stockists, with reason and photo (audited) |
| `POST`, `GET /api/v1/brands/{id}/return-requests`, `GET /api/v1/return-requests` | the brand, ops | Return requests |
| `POST /api/v1/stock-counts`, `GET /api/v1/stockists/{id}/stock-counts[/open]`, `GET /api/v1/stock-counts/{id}`, `POST /api/v1/stock-counts/{id}/submit` | stockist, ops | Blind stock counts |

## Public Kotlin API (`com.microstock.inventory.api`)

`InventoryApi`: `availability`, `availabilityAtStockist`, `reserve`, `confirm`, `release`,
`reservationForOrder`, `checkPick`, `pick`, `countAccuracyBps`, `storageHeld` (billing, step 8). Orders (step 4) and dispatch (step 5) call these in process.

## Events

Publishes `StockReceived`, `StockReserved`, `StockReleased`, `StockPicked`, `StockAdjusted`, `LowStock`,
`BatchNearExpiry`. Consumes `OrderPaid` (confirm), `OrderCancelled` (release) and `StockistSuspended`
(release holds, flag the stock for transfer).

## Rules enforced

INV-01 (ledger and trigger), INV-02 (refused at planning and at receiving under `shelfLife.minMonthsAtReceiving`, 3 months), INV-03 (FEFO allocation
and pick check), INV-04 (row locks `FOR UPDATE`, ordered by id), INV-05 (expiry job), INV-06 (one pool
per SKU per stockist), INV-07 (short-dated units are not sellable or pickable; hourly near-expiry scan),
INV-08 (blind count, adjustment movements, accuracy score), IDN-02/IDN-03 (only approved stockists in the
brand's city get stock; a stockist sees only their own).

## Tests

Unit and property tests in this module (`ShelfLifeTest`, `AllocationTest`, `StockCountResultTest`,
`InboundPlanningTest`). Integration tests in `backend/app` under `inventory/`: `ReceivingIT`,
`ReservationsIT` (100 parallel checkouts for 10 units; random operation sequences keep the ledger and
batches in step), `StockCountIT`, `MilestoneStep3IT`.
