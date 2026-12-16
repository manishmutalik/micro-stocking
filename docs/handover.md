# Micro-Stocking Network — Claude Code Handover

Dec 16, 2026 · @Manish

## How to use this handover

This document tells Claude Code what to build, module by module, for the Micro-Stocking Network: a same-day delivery service sold only to brands, with stock held by verified home stockists and delivered by third-party carriers.

**What Claude Code should produce**

- A monorepo with a Kotlin/Spring Boot backend split into modules, three Next.js web apps, a React Native stockist app and a Shopify app
- Code a human developer can read and take over: every module self-contained, every public function documented, every business rule traceable to this document
- Tests for every business rule, and a README per module

**How to work through it**

1. Read sections 1–4 first: standards, layout and settings apply to every module.
2. Build modules in the order given in "Build sequence", one module per working session or pull request.
3. For each module, implement the data model, the API, the events and the rules exactly as listed, then the tests that prove each rule.
4. Stop and ask when something falls under "Open decisions". Never invent prices, legal treatment or business rules.

**Rule IDs:** every business rule in this document has an ID such as `INV-03`. Put the ID in the code comment above the code that enforces it, and in the name or description of the test that proves it.

**Source documents:** Business Plan, App Flow and Technology Stack docs. Where this handover and those documents differ, this handover wins for code.

## Coding standards

The code must read like a well-kept handbook: a new developer should understand any module from its README and comments alone, without asking anyone.

**Module rules**

- Each backend module is a separate Gradle module with its own package (`com.microstock.<module>`), its own database tables and its own README.
- A module talks to another module only through that module's public API interface (in its `api` package) or through events. Never read another module's tables or call its internal classes.
- Each module has the same internal layout: `api` (public interface and DTOs), `domain` (entities and rules), `application` (use cases), `infrastructure` (database, outside services), `web` (REST controllers).
- Web and mobile apps follow the same idea: one folder per feature, with its screens, hooks and API calls together.

**Comment rules**

- Every file starts with a short header comment: what the file is for, and which module and rule IDs it relates to.
- Every public class, function and API endpoint has a KDoc (Kotlin) or TSDoc (TypeScript) comment: what it does, its parameters, what it returns, and what errors it raises.
- Comments explain *why*, not *what*. Write "// INV-04: reserve before payment so two customers can't buy the last unit", not "// reserve stock".
- Every business rule in code carries its rule ID from this document.
- No magic numbers: every price, limit or threshold comes from Business settings, with a comment naming the setting.
- Keep functions short (aim for under 40 lines) and name things in plain English: `reserveStockForOrder`, not `rsvStk`.

**Example of the expected style**

```kotlin
/**
 * Reserves stock for every line of a new order at one stockist.
 *
 * Rules: INV-04 (reserve before payment), INV-05 (reservation expires).
 *
 * @param orderId the order being placed
 * @param stockistId the stockist chosen by the dispatch module
 * @return a reservation that must be confirmed or released
 * @throws InsufficientStockException if any line can't be fully reserved
 */
fun reserveStockForOrder(orderId: OrderId, stockistId: StockistId): Reservation {
    // INV-05: the hold expires after `reservation.holdMinutes` (Business settings)
    // so abandoned checkouts don't lock stock forever.
    ...
}
```

**Tests and documentation**

- Every rule ID has at least one test, named after the behaviour: `rejects dispatch of a unit with under 45 days of shelf life left (INV-07)`.
- Unit tests for domain rules, integration tests with Testcontainers (Postgres, Redis) for each module, and end-to-end tests for the main order flow.
- Each module README covers: purpose, data it owns, public API, events published and consumed, rules implemented, and how to run its tests.
- Record important design choices as short decision records in `docs/decisions/`.
- Language and tools: Kotlin with ktlint and detekt; TypeScript in strict mode with ESLint and Prettier; OpenAPI specs generated from the backend and used to generate the TypeScript API client.

## Repository layout and shared foundations (module 0)

One monorepo holds everything. The backend is one Spring Boot application made of separate modules (a modular monolith), so modules can later be split into services without a rewrite.

```text
micro-stocking/
├─ backend/                    # Kotlin, Spring Boot, Gradle multi-module
│  ├─ app/                     # Entry point: wires all modules, security, config
│  ├─ shared/                  # Money, IDs, errors, outbox, settings, auditing
│  ├─ identity/                # Module 1
│  ├─ catalogue/               # Module 2
│  ├─ inventory/               # Module 3
│  ├─ orders/                  # Module 4
│  ├─ dispatch/                # Module 5
│  ├─ delivery/                # Module 6
│  ├─ payments/                # Module 7
│  ├─ notifications/           # Module 8
│  ├─ integration-shopify/     # Module 9 (backend side)
│  └─ reporting/               # Module 14
├─ apps/
│  ├─ storefront/              # Module 10, Next.js
│  ├─ brand-portal/            # Module 11, Next.js
│  ├─ ops-console/             # Module 12, Next.js
│  ├─ stockist-app/            # Module 13, React Native (Expo)
│  └─ shopify-app/             # Module 9 (Shopify-facing app), TypeScript
├─ packages/
│  ├─ api-client/              # Generated from the backend OpenAPI spec
│  ├─ ui/                      # Shared design system (web)
│  └─ config/                  # Shared ESLint, TypeScript, Prettier config
├─ infra/                      # Terraform for AWS (Mumbai region)
└─ docs/                       # Decision records, runbooks, this handover
```

**Shared foundations to build first**

| Piece | What it does |
| --- | --- |
| `Money` type | Rupee amounts stored as integer paise; never floating point |
| Typed IDs | `BrandId`, `OrderId`, `StockistId` and so on, so IDs can't be mixed up |
| `city_id` on every record | Every table carries a city, so data and routing can later be split by city |
| Error model | One error format for all APIs: code, message, details, request ID |
| Transactional outbox | Each module writes its events to an outbox table in the same database transaction; a relay publishes them (in-process at first, Kafka later) |
| Idempotency | Every create-order, payment, carrier and webhook call takes an idempotency key and is safe to retry |
| Audit log | Who changed what and when, for stock, money, settings and approvals |
| Settings service | Reads Business settings (next section) from a database table, cached, editable from the ops console |
| Auth | JWT-based; roles: `customer`, `stockist`, `brand_user`, `ops`, `admin` |
| Local setup | `docker compose up` starts Postgres with PostGIS, Redis and a fake carrier and payment server |
| CI | GitHub Actions: lint, test and build every module and app on each pull request |

**Acceptance:** a new developer can clone the repo, run one command and see all apps start against local services with seed data (1 city, 1 area, 3 stockists, 3 brands, 20 SKUs).

## Business settings

Every number below is a planning assumption that will change, so it must live in the `settings` table (per city where noted), never in code. Seed these values; ops can edit them.

| Setting key | Starting value | Used by |
| --- | --- | --- |
| `plan.fulfil.monthlyFee` | ₹7,500 | Payments |
| `plan.fulfil.commissionPct` | 9% | Payments |
| `plan.fulfil.fulfilmentFee` | ₹18 per order | Payments |
| `plan.storefront.monthlyFee` | ₹799 (first month free) | Payments |
| `plan.storefront.commissionPct` | 10% | Payments |
| `plan.storefront.pickFee` | ₹15 per order | Payments |
| `fees.deliveryPerOrder` | ₹59 | Orders, Payments |
| `fees.storagePerUnitMonth` | ₹3 | Payments |
| `delivery.expressFee` | ₹99 | Orders |
| `delivery.sameDayWindow` | 18:00–21:00 (per city) | Orders, Dispatch |
| `delivery.smallOrderThreshold` | ₹750 | Orders |
| `delivery.otpRequiredAbove` | ₹1,500 | Delivery |
| `carrier.maxSharePct` | 60% | Dispatch |
| `shelfLife.minMonthsAtInbound` | 12 months | Catalogue, Inventory |
| `shelfLife.minDaysAtDispatch` | 45 days | Inventory |
| `reservation.holdMinutes` | 15 | Inventory |
| `stockist.retainerMonthly` | ₹1,200 | Payments |
| `stockist.perOrderPay` | ₹15 | Payments |
| `stockist.accuracyBonusPerOrder` | ₹5 | Payments |
| `stockist.storagePayPerUnitMonth` | ₹2 | Payments |
| `stockist.firstMonthGuarantee` | ₹3,000 | Payments |
| `quality.minStockAccuracyPct` | 98% | Reporting, Payments |
| `quality.minOnTimePackPct` | 97% | Reporting, Payments |
| `area.openMinBrands` | 3 brands | Ops console |
| `area.openMinOrdersPerBrandMonth` | 40 orders | Ops console |
| `tds.stockistCommissionPct` | 2% (section 194H) | Payments |

Changing a setting takes effect for new orders only; existing orders keep the values they were priced with (store the applied values on the order).

## Module 1: Identity and access

**Purpose:** who someone is and what they may do: OTP login for customers and stockists, brand user accounts, staff single sign-on, and stockist verification.

**Owns:** `users`, `roles`, `otp_challenges`, `sessions`, `brand_users`, `stockist_profiles` (address, map location, area, status), `stockist_documents` (ID, address proof, police verification, society NOC, FSSAI registration), `staff_users`.

**Public API**

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /auth/otp/request`, `POST /auth/otp/verify` | Customers, stockists | Phone OTP login; returns a JWT |
| `POST /auth/staff/sso` | Staff | Google Workspace or Microsoft Entra sign-in |
| `POST /brand-users/invite` | Brand admin | Invite a teammate to the brand portal |
| `POST /stockists/applications` | Applicants | Submit a stockist application with documents |
| `PATCH /stockists/{id}/verification` | Ops | Approve or reject each check |
| `GET /me` | Anyone signed in | Profile, roles and permissions |

**Events published:** `StockistApproved`, `StockistSuspended`, `StockistReactivated`, `BrandUserAdded`.

**Rules**

- `IDN-01` An OTP is valid for 5 minutes and allows at most 5 attempts; requests are rate-limited per phone number.
- `IDN-02` A stockist can't be assigned stock or orders until every check is approved: ID, address, police verification, society NOC and FSSAI registration for the storage point.
- `IDN-03` Brand users see only their own brand's data; stockists see only orders and stock assigned to them; enforced in the API layer and by row-level filters on every query.
- `IDN-04` Stockist documents are encrypted at rest; every view is written to the audit log.
- `IDN-05` Staff sign in only through single sign-on; no staff passwords are stored.

**Acceptance:** a stockist application moves from submitted to approved only when all five checks pass; a brand user can't read another brand's data through any endpoint (tested).

## Module 2: Catalogue

**Purpose:** brands and their products: brand verification, plan choice, SKUs, prices and images, and the Storefront page settings.

**Owns:** `brands` (legal name, GST, FSSAI licence, bank details reference, plan: `FULFIL` or `STOREFRONT`, status), `brand_documents`, `skus` (name, pack size, MRP, selling price, weight, shelf life in months, barcode, cold-chain flag), `sku_images` (stored in S3), `storefront_settings` (store address/slug, logo, banner, story, brand theme, delivery-fee policy, packing labels), \`brand\_themes\` (primary and accent colours, derived tints and text colours, font choice, version).

**Public API**

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /brands` | Brand signup | Create a brand with documents and plan choice |
| `PATCH /brands/{id}/verification` | Ops | Approve or reject the brand |
| `POST /brands/{id}/skus`, `PATCH /skus/{id}` | Brand users | Add or edit SKUs |
| `PUT /brands/{id}/storefront` | Brand users | Save Storefront page settings, brand theme (colours, font) and delivery-fee policy; returns a contrast check |
| `GET /storefront/{slug}` | Public | Brand page data: brand, products, prices (only verified brands and SKUs) |

**Events published:** `BrandApproved`, `BrandPlanChanged`, `SkuCreated`, `SkuUpdated`, `SkuDeactivated`.

**Rules**

- `CAT-01` A SKU is rejected if it needs a cold chain or its shelf life is under `shelfLife.minMonthsAtInbound` (12 months).
- `CAT-02` A brand's products appear on the public Storefront only after brand verification (GST, FSSAI licence, bank account) is approved.
- `CAT-03` A Storefront page shows only that brand's products: no other brands, no cross-brand search, no recommendations.
- `CAT-04` Delivery-fee policy is one of: pass the full fee to the customer, absorb it, or absorb it above an order value the brand sets.
- `CAT-05` A brand can move from `STOREFRONT` to `FULFIL` without changing its SKUs, stock or stockists; the plan change takes effect from the next billing month.
- `CAT-06` Each brand can customise its Storefront with its own logo, banner and brand colours (a primary and an optional accent colour, entered as hex or suggested automatically from the uploaded logo), plus one font from an approved list. From these, the system derives a tint, a fill tone and a text tone for each colour, and the theme is stored as design tokens (CSS variables) with a version number.
- `CAT-07` Brand colours must stay readable: text on any brand colour must reach at least 4.5:1 contrast. If the brand's colour fails, the system automatically picks a darker or lighter text tone and shows the brand a preview with a short note; if no readable combination exists, it falls back to the default theme. Brands change colours, logo and font only, never the page layout or the checkout steps, so the minimal-tap flow stays the same for every brand.

**Acceptance:** an unverified brand's page returns not found; a 10-month-shelf-life SKU is rejected with a clear message (tested).

## Module 3: Inventory (stock ledger)

**Purpose:** exactly how many units of each SKU and batch sit with each stockist, and why that number changed. This is the most important module for trust: brands pay for accuracy.

**Owns:** `stock_batches` (SKU, stockist, batch number, expiry date, on-hand quantity), `stock_movements` (append-only ledger: inbound, reserve, release, pick, return, write-off, count adjustment, transfer, each with quantity, reason, actor, photo link), `inbound_notes` (expected stock per stockist), `reservations`, `stock_counts`.

**Public API**

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /inbound-notes` | Brand users, ops | Plan stock to send to named stockists; returns QR labels |
| `POST /inbound-notes/{id}/receive` | Stockist app | Record scanned cartons, batches, expiries, photo; flag mismatches |
| `GET /availability?sku=&area=` | Internal (orders, Shopify sync) | Sellable units by area |
| `POST /reservations`, `/confirm`, `/release` | Internal (orders) | Hold stock for checkout, then confirm or release |
| `POST /stock-counts` | Stockist app, ops | Monthly or surprise count; differences become adjustments |
| `POST /transfers` | Ops | Move stock between stockists or back to the brand |

**Events published:** `StockReceived`, `StockReserved`, `StockReleased`, `StockPicked`, `StockAdjusted`, `LowStock`, `BatchNearExpiry`. **Consumed:** `OrderPaid`, `OrderCancelled`, `StockistSuspended`.

**Rules**

- `INV-01` On-hand quantity is never edited directly; it is always the sum of `stock_movements`. Every movement records who, when, why and (for physical moves) a photo.
- `INV-02` Inbound stock with under `shelfLife.minMonthsAtInbound` left is refused at receiving.
- `INV-03` Picking always takes the batch with the earliest expiry first (first-expiry-first-out).
- `INV-04` Stock is reserved at checkout, before payment, so two customers can't buy the last unit; use a database row lock or a Redis lock plus a database check.
- `INV-05` A reservation not confirmed within `reservation.holdMinutes` is released automatically.
- `INV-06` One stock pool per SKU per stockist serves both plans and all channels; available = on hand − reserved.
- `INV-07` A unit with under `shelfLife.minDaysAtDispatch` (45 days) left is never picked; the batch is flagged `BatchNearExpiry` for the brand to pull back.
- `INV-08` A count difference creates an adjustment movement and counts against the stockist's accuracy score.

**Acceptance:** 100 parallel checkouts for the last 10 units produce exactly 10 confirmed orders; on-hand always equals the ledger sum (property-based test).

## Module 4: Orders and checkout

**Purpose:** carts and orders from both plans, their prices and fees, and the order life cycle from placed to delivered.

**Owns:** `carts`, `orders` (channel `STOREFRONT` or `FULFIL`, brand, customer, address with map location, delivery option, applied fees and settings snapshot, status), `order_lines`, `order_status_history`, `customers` (stored per brand), `customer_addresses`.

**Order states:** `PLACED` → `PAID` → `ASSIGNED` (stockist chosen) → `PACKED` → `PICKED_UP` → `DELIVERED`, or `CANCELLED`, `FAILED_DELIVERY`, `RESCHEDULED`, `REFUNDED`.

**Public API**

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /storefront/{slug}/cart`, `PATCH /carts/{id}` | Storefront | Create and edit a cart for one brand |
| `POST /carts/{id}/quote` | Storefront | Check serviceability; price lines, delivery fee and express option |
| `POST /carts/{id}/checkout` | Storefront | Reserve stock and create a payment; idempotent |
| `POST /orders/import` | Shopify module | Create a Fulfil order from a Shopify order |
| `GET /orders/{id}/tracking` | Public (signed link) | Status for the tracking page |
| `POST /orders/{id}/reschedule`, `/issues` | Tracking page | Customer self-service: reschedule, instructions, report an issue with a photo |
| `GET /brands/{id}/orders` | Brand users | Order list and export |

**Events published:** `OrderPlaced`, `OrderPaid`, `OrderCancelled`, `OrderStatusChanged`, `OrderIssueReported`. **Consumed:** `PaymentCaptured`, `PaymentFailed`, `StockistAssigned`, `OrderPacked`, `DeliveryStatusChanged`.

**Rules**

- `ORD-01` A Storefront cart holds products from one brand only.
- `ORD-02` Orders are prepaid only (UPI or card); there is no cash on delivery.
- `ORD-03` The delivery fee is `fees.deliveryPerOrder`; who pays it follows the brand's delivery-fee policy (`CAT-04`). Orders under `delivery.smallOrderThreshold` always show a customer delivery fee, unless combined into one drop (`DSP-05`).
- `ORD-04` Delivery options are the same-day window (`delivery.sameDayWindow`) or express for `delivery.expressFee`; an address outside every active area is refused at quote time.
- `ORD-05` Every order stores the settings and fees applied when it was placed; later setting changes never reprice it.
- `ORD-06` Customer records belong to one brand and are never visible to another brand or used for marketing by the network.
- `ORD-07` Automatic fixes on the tracking page: a late delivery refunds the delivery fee; a photo-confirmed damaged item triggers a reship below a value limit (setting `support.autoReshipLimit`, value to be agreed); everything else goes to the ops exceptions inbox.

**Acceptance:** a cart can't mix brands; an unpaid checkout releases its stock after the hold time; the tracking page works from a signed link without login.

## Module 5: Routing and dispatch

**Purpose:** decide which stockist packs each order, group orders into delivery slots and trips, and manage cities and areas.

**Owns:** `cities`, `areas` (PostGIS polygons, status: planned, open, paused), `stockist_availability` (days, slot hours, max orders per slot, leave), `assignments` (order → stockist, score breakdown), `trips` (one carrier booking holding one or more drops), `trip_drops`, `area_brand_commitments`.

**Public API**

| Endpoint | Who | Does |
| --- | --- | --- |
| `PUT /stockists/{id}/availability` | Stockist app | Set slots, capacity and leave |
| `GET /stockists/{id}/pick-list?slot=` | Stockist app | Orders to pack for a slot, with channel and packing instructions |
| `POST /assignments/{orderId}/override` | Ops | Move an order to another stockist |
| `GET /slots/{id}/trips` | Ops | Trip plan for a slot before carriers are booked |
| `POST /areas`, `PATCH /areas/{id}` | Ops | Create, open or pause an area |

**Events published:** `StockistAssigned`, `AssignmentFailed`, `TripPlanned`. **Consumed:** `OrderPaid`, `StockistSuspended`, `OrderPacked`, `StockAdjusted`.

**Rules**

- `DSP-01` An order goes to a stockist in the customer's area who holds every line, is available for the slot and has capacity left. Score candidates on distance, the stockist's share of the area's orders this month (fair rotation), and reliability (accuracy and on-time scores). Store the score breakdown on the assignment.
- `DSP-02` If no single stockist holds every line, split the order across the fewest stockists; if none can fill it, raise `AssignmentFailed` to the ops exceptions inbox.
- `DSP-03` A stockist who can't fulfil ("can't fulfil" in the app) or misses the pack deadline is skipped and the order is reassigned to the next candidate.
- `DSP-04` A set time before each slot (setting `dispatch.planLeadMinutes`), group packed orders into trips by stockist and drop area; use multi-drop trips only where the chosen carrier supports them.
- `DSP-05` Orders for the same address and slot, from any brands, become one drop.
- `DSP-06` No carrier gets more than `carrier.maxSharePct` of a city's trips in a rolling 7 days.
- `DSP-07` An area moves to `open` only when it has at least `area.openMinBrands` brands committed to `area.openMinOrdersPerBrandMonth` orders a month and at least one approved stockist.

**Acceptance:** with 3 stockists holding the same SKU, 300 orders spread within 10% of each other's share; a suspended stockist receives no new assignments (tested).

## Module 6: Delivery (carrier adapters)

**Purpose:** book, track and settle trips with third-party carriers. The network runs no fleet of its own, and stockists never deliver.

**Owns:** `carriers` (Porter, Borzo, Shadowfax; enabled per city), `carrier_bookings` (trip, carrier, external ID, quoted and final price, status), `carrier_events` (raw webhook payloads, kept for audit), `proof_of_delivery` (photo, OTP check, time), `failed_deliveries` (reason, cost, who pays).

**Design:** one `CarrierAdapter` interface with an implementation per carrier. The rest of the system never calls a carrier directly.

```kotlin
/** One implementation per carrier. Keep carrier-specific quirks inside the adapter. */
interface CarrierAdapter {
    /** Price and serviceability for a pickup and one or more drops. */
    fun quote(request: TripRequest): CarrierQuote
    /** Book the trip; must be idempotent on request.idempotencyKey. */
    fun book(request: TripRequest): CarrierBooking
    fun cancel(bookingId: CarrierBookingId): CancelResult
    /** Turn a raw webhook into our status model. */
    fun parseWebhook(payload: String, headers: Map<String, String>): DeliveryUpdate
    /** Whether this carrier accepts several drops in one booking. */
    val supportsMultiDrop: Boolean
}
```

**Public API:** `POST /carriers/{code}/webhook` (one endpoint per carrier, signature checked), `POST /trips/{id}/book` (ops, manual booking in early pilot), `GET /trips/{id}`.

**Events published:** `TripBooked`, `DeliveryStatusChanged` (picked up, out for delivery, delivered, failed), `DeliveryFailed`. **Consumed:** `TripPlanned`, `OrderCancelled`.

**Rules**

- `DLV-01` Book the cheapest carrier that can serve the trip in time, subject to `carrier.maxSharePct` (`DSP-06`); if booking fails, try the next carrier automatically.
- `DLV-02` Every delivery needs a photo from the rider; orders above `delivery.otpRequiredAbove` also need the customer's OTP.
- `DLV-03` Every webhook is stored raw, de-duplicated by carrier event ID and processed idempotently.
- `DLV-04` A failed delivery records its cause and cost: customer not available or wrong address (customer pays a re-delivery fee or the brand's policy applies), refused (customer, under prepaid terms), carrier damage or loss (claim from the carrier), stockist packing error (network, counted against the stockist's accuracy).
- `DLV-05` Phase 1 may book trips by hand in the carrier apps; the adapter still records each booking so data is complete. API booking replaces it per carrier when access is granted.

**Acceptance:** a sandbox or fake adapter passes the same contract tests as every real adapter; a duplicate webhook changes nothing.

## Module 7: Payments, billing and payouts

**Purpose:** collect customer payments for Storefront orders, bill brands for plans and fees, pay stockists, and keep an exact record of every rupee.

**Owns:** `payments` (gateway, gateway payment ID, amount, status), `refunds`, `ledger_entries` (double-entry: every movement of money has a debit and a credit), `brand_invoices` and `brand_statements` (weekly), `plan_subscriptions`, `stockist_earnings` (monthly lines: retainer, per order, accuracy bonus, storage, guarantee top-up, TDS), `payouts`.

**Design:** a `PaymentGateway` interface with a Razorpay implementation first; a second gateway can be added for failover without touching other modules.

**Public API:** `POST /payments/razorpay/webhook`, `POST /payments/{orderId}/refund` (ops or automatic fix), `GET /brands/{id}/statements`, `GET /stockists/{id}/earnings`, `POST /payouts/run` (ops, weekly or monthly).

**Events published:** `PaymentCaptured`, `PaymentFailed`, `RefundIssued`, `StatementIssued`, `PayoutSent`. **Consumed:** `OrderPlaced`, `OrderDelivered`, `OrderCancelled`, `DeliveryFailed`, `StockAdjusted`, `BrandPlanChanged`.

**Rules**

- `PAY-01` Amounts are integer paise; every money change writes balanced ledger entries in the same transaction; ledger entries are never edited, only reversed.
- `PAY-02` Brand fees per order: commission on order value plus pick or fulfilment fee plus delivery fee, using the rates stored on the order (`ORD-05`). Storage is billed monthly per unit held at month end, by day count.
- `PAY-03` Plan fees are billed monthly in advance; Storefront brands get the first month free (`plan.storefront.monthlyFee`).
- `PAY-04` Weekly brand statement: sales collected − fees − refunds charged to the brand = payout (Storefront); fees only, invoiced (Fulfil).
- `PAY-05` Stockist monthly earnings: retainer + per-order pay + accuracy bonus (only if both quality thresholds are met that month) + storage pay; top up to `stockist.firstMonthGuarantee` in the first month; deduct TDS at `tds.stockistCommissionPct`.
- `PAY-06` Every gateway webhook is verified by signature, stored and processed idempotently; payment status is reconciled with the gateway daily.
- `PAY-07` How Storefront payments are collected (through the network's gateway account or each brand's own) is an open decision. Build behind the `PaymentGateway` interface so either can be switched on; do not hard-code one.

**Acceptance:** the ledger balances to zero after any sequence of payments, refunds and payouts (property-based test); a statement can be recomputed from the ledger alone.

## Module 8: Notifications

**Purpose:** send every message (WhatsApp, SMS, push, email) from one place, in the brand's name for customer messages.

**Owns:** `notification_templates` (per event, channel and language; brand name and logo filled in), `notifications` (recipient, channel, status, provider message ID), `notification_preferences`.

**Design:** a `MessageChannel` interface with implementations for WhatsApp (via a provider such as Gupshup or Interakt), SMS (MSG91 or similar, DLT-registered templates), push (Firebase Cloud Messaging) and email. Other modules publish events; this module decides who to tell and how.

| Event | Customer | Brand | Stockist | Ops |
| --- | --- | --- | --- | --- |
| `OrderPaid` | Confirmation (brand's name) | New order | — | — |
| `StockistAssigned` | — | — | Pick request with pack deadline | — |
| `DeliveryStatusChanged` (out for delivery) | Tracking link with reschedule option | — | — | — |
| `DeliveryFailed` | Reschedule link | Notice | — | Exception |
| `LowStock` | — | Restock alert | — | Rebalance hint |
| `BatchNearExpiry` | — | Pull-back alert | Set aside | Alert |
| `AssignmentFailed`, missed pack deadline | Delay notice if needed | — | Reminder | Exception |
| `StatementIssued`, `PayoutSent` | — | Statement | Earnings | — |

**Rules**

- `NTF-01` Customer messages always use the brand's name as the sender name or first words; the network's name appears only in small print.
- `NTF-02` If WhatsApp fails, fall back to SMS; every send is logged with its outcome.
- `NTF-03` Templates support English, Hindi and Marathi; stockist messages default to the stockist's chosen language.
- `NTF-04` A failed provider never blocks the order flow: sends are queued and retried.

**Acceptance:** each event in the table produces the listed messages in a test with fake channels.

## Module 9: Shopify integration (Fulfil plan)

**Purpose:** connect a brand's Shopify store so its orders flow into the network and stock and tracking flow back, while the brand keeps its customer.

**Two parts:**

- `apps/shopify-app`: a Shopify app built with Shopify's app framework (TypeScript). It handles install and OAuth, the in-Shopify settings screen (SKU mapping, cities, delivery options), and receives Shopify webhooks.
- `backend/integration-shopify`: stores connections, maps Shopify products to SKUs, turns Shopify orders into network orders, and writes stock and tracking back.

**Owns:** `shopify_shops` (shop domain, brand, encrypted access token, status), `shopify_sku_map`, `shopify_order_links` (Shopify order ID ↔ network order ID), `shopify_sync_log`.

**Flows**

1. **Install:** brand installs the app → OAuth → shop linked to a verified `FULFIL` brand.
2. **Map SKUs:** each Shopify product variant is matched to a verified SKU; unmatched variants are ignored and listed for the brand.
3. **Orders in:** order-created webhook → if the address is in an open area and every line is mapped and in stock, call `POST /orders/import`; otherwise leave the order for the brand's own shipping and record why.
4. **Stock out:** on every stock change, push available quantity per city to Shopify inventory (debounced).
5. **Tracking out:** on pickup and delivery, write fulfilment and tracking back to the Shopify order so the brand's own emails go out.
6. **Delivery options at checkout:** offer same-day and express as Shopify shipping rates for serviceable addresses.

**Rules**

- `SHP-01` Every webhook is verified by its signature and processed idempotently by Shopify webhook ID.
- `SHP-02` Fulfil customer data is stored only against that brand (`ORD-06`) and never shown in any other brand's views or the Storefront.
- `SHP-03` An order that can't be served (outside area, unmapped item, no stock) is never half-imported: either the whole order is accepted or none of it.
- `SHP-04` Stock pushed to Shopify is available stock minus a safety buffer (setting `shopify.stockBuffer`, default 0) to avoid overselling.
- `SHP-05` Uninstalling the app stops all syncing immediately and marks the connection inactive; existing orders still complete.

**Acceptance:** with a Shopify development store, a test order is imported, packed, delivered and shows tracking in Shopify; a duplicate webhook creates no second order.

## Module 10: Storefront web app

**Purpose:** the hosted store page a Storefront brand shares on Instagram and WhatsApp, with checkout and order tracking. Customers never install an app.

**Stack:** Next.js (App Router), TypeScript, Tailwind CSS, shared `ui` package, generated `api-client`. Server-rendered pages for fast loads from social links.

**Pages (folder per feature under `app/`)**

| Route | Shows |
| --- | --- |
| `/[brandSlug]` | Brand logo, banner, story, product grid, "same-day delivery in Pune" badge |
| `/[brandSlug]/p/[sku]` | Product: images, price, pack size, best-before range, add to cart |
| `/[brandSlug]/cart` | Cart, delivery fee per the brand's policy, small-order fee note |
| `/[brandSlug]/checkout` | Phone OTP, address with map pin, delivery option, Razorpay checkout |
| `/t/[signedToken]` | Tracking: status timeline, reschedule, delivery instructions, report an issue with photo, reorder link |

**Rules**

- `STF-01` Only one brand per page and per cart; no search across brands, no recommendations, no other brands' products (`CAT-03`, `ORD-01`).
- `STF-02` Serviceability is checked as soon as an address or pincode is entered, before payment (`ORD-04`).
- `STF-03` Prices and fees shown always come from the backend quote; the front end never calculates money.
- `STF-04` Pages must load fast on mid-range Android phones on 4G: aim for under 2.5 seconds to show the main content, with optimised images.
- `STF-05` The tracking page works from its signed link without login and shows the brand's name and logo, not the network's.
- `STF-06` Every Storefront page (store, product, cart, checkout and tracking) applies the brand's theme (`CAT-06`): the brand's colours replace the default lavender for buttons, links, selected states and the header, and the brand's font replaces the default. Status colours (paid, packing, delivered, failed) stay the same for every brand so meaning stays consistent. The theme loads with the page (server-rendered CSS variables), so there is no flash of the default colours.

**Acceptance:** a customer can go from an Instagram link to a paid order in under a minute on a phone; Lighthouse mobile performance score of 85 or more on the brand page.

## Module 11: Brand portal

**Purpose:** the self-serve web app where brands sign up, manage products and stock, set up their Storefront or Shopify connection, and see orders and statements, with no calls needed.

**Stack:** Next.js, TypeScript, Tailwind CSS, shadcn/ui via the shared `ui` package, TanStack Table, React Hook Form with Zod.

**Features (folder per feature)**

| Feature | What the brand does |
| --- | --- |
| `onboarding` | Sign up, upload GST and FSSAI documents, bank details, choose plan (Fulfil or Storefront), track verification |
| `catalogue` | Add and edit SKUs, images, prices; see rejected SKUs and why |
| `storefront` | Store page settings including logo, banner, brand colours (with colours suggested from the logo) and font, a live phone preview, delivery-fee policy, packing labels, store link and QR code (Storefront plan only) |
| `shopify` | Install link, connection status, SKU mapping, sync errors (Fulfil plan only) |
| `stock` | Plan inbound stock per stockist (system suggests a split), print QR labels, see stock by area, stockist and batch, expiry and low-stock alerts, request returns |
| `orders` | Order list, status, issues, export; customer list (own customers only) |
| `billing` | Plan, weekly statements, invoices, payouts |
| `team` | Invite and remove brand users |

**Rules**

- `BRP-01` Every screen shows only the signed-in brand's data (`IDN-03`).
- `BRP-02` Storefront features are hidden for Fulfil brands and Shopify features for Storefront brands; a brand can request a plan change from `billing` (`CAT-05`).
- `BRP-03` Stock figures shown come from the inventory ledger, never from a cached copy older than one minute.
- `BRP-04` Every form explains rejections in plain language (for example, "Shelf life must be at least 12 months").

**Acceptance:** a new Storefront brand can go from sign-up to a live store link (after ops verification) without contacting anyone.

## Module 12: Ops console

**Purpose:** the internal web app where the operations team runs the network: approvals, the live map, dispatch, exceptions, money and settings.

**Stack:** Next.js, TypeScript, shared `ui` package, map view with Google Maps JavaScript API or Ola Maps; staff sign in with single sign-on (`IDN-05`).

**Features (folder per feature)**

| Feature | What ops does |
| --- | --- |
| `approvals` | Review brand and stockist applications and documents; approve or reject each check |
| `network-map` | Stockists by area with stock levels, today's orders, capacity and monthly order share |
| `dispatch` | Slot trip plans, assignment overrides, manual carrier booking in the early pilot |
| `exceptions` | One inbox: failed assignments, missed pack deadlines, failed deliveries, stock mismatches, customer issues, Shopify sync errors |
| `areas` | Create areas on the map, record brand commitments, open or pause areas (`DSP-07`) |
| `stock` | Transfers between stockists, returns to brands, count reviews, write-offs |
| `finance` | Refunds, statements, stockist earnings, payout runs, reconciliation reports |
| `settings` | Edit Business settings with an audit trail |
| `pilot` | Stop-condition dashboard: orders per stockist per day, on-time packing, committed brands |

**Rules**

- `OPS-01` Every action that changes stock, money, settings or approvals asks for a reason and is written to the audit log.
- `OPS-02` Roles: `ops` can run daily operations; only `admin` can change settings, run payouts or write off stock above a limit (setting `ops.writeOffApprovalLimit`).
- `OPS-03` The exceptions inbox is ordered by urgency: deliveries due in the current slot first.

**Acceptance:** an ops user can resolve each exception type from the inbox without using the database directly.

## Module 13: Stockist mobile app

**Purpose:** the only mobile app. Stockists (often homemakers and retirees) use it to receive stock, pack orders, hand them to carrier riders and see their earnings. It must be simple enough to learn from one short video.

**Stack:** React Native with Expo, TypeScript, Expo Router, TanStack Query, offline store (WatermelonDB or SQLite), react-native-vision-camera with a code scanner, Expo Notifications, EAS Build and Update. Android first.

**Screens (folder per feature)**

| Feature | What the stockist does |
| --- | --- |
| `apply` | Phone OTP, application form, document photos, application status |
| `home` | Today at a glance: orders to pack, next pickup time, alerts |
| `receive` | Open an inbound note, scan each carton, confirm batch and expiry, photo of stock on the shelf, flag damage |
| `pack` | Pick list for the slot; scan each item (wrong item or short-dated unit is blocked); photo of the sealed pack; mark ready, or "can't fulfil" |
| `handover` | Show the order QR to the rider, rider scans it, handover photo |
| `availability` | Set days, slot hours, maximum orders per slot, leave |
| `count` | Guided monthly stock count, item by item |
| `earnings` | Monthly retainer, per-order pay, accuracy bonus, storage, guarantee top-up, TDS, payouts |
| `help` | Short how-to videos, contact ops |

**Rules**

- `STK-01` Every scan, photo and status change is saved on the phone first and uploaded in the background, so nothing is lost when the network drops; uploads retry until confirmed.
- `STK-02` Large buttons, few words, clear icons; the app supports English, Hindi and Marathi.
- `STK-03` The pack screen blocks any unit that fails `INV-03` (wrong batch order) or `INV-07` (under 45 days left) and explains why in one line.
- `STK-04` Stockists never deliver; the app has no delivery or navigation screens.
- `STK-05` Push alerts for new pick requests include the pack deadline; a reminder goes out before it.

**Acceptance:** a full receive → pack → handover cycle works in airplane mode and syncs correctly when the phone reconnects (tested on a low-end Android device).

## Module 14: Reporting

**Purpose:** the numbers that run the business: stockist quality scores, brand dashboards, pilot stop conditions and city metrics, computed from events without slowing the live database.

**Owns:** read-model tables updated from events (`stockist_quality_monthly`, `brand_daily_metrics`, `area_daily_metrics`, `carrier_performance`); later, a data warehouse fed from the event stream.

**Key metrics**

| Metric | Definition | Used for |
| --- | --- | --- |
| Stock accuracy | 1 − (absolute count differences ÷ units held), per stockist per month | Accuracy bonus, contract reviews |
| On-time packing | Orders packed before deadline ÷ orders assigned | Accuracy bonus, routing score |
| Orders per stockist per day | Delivered orders ÷ active stockist days | Pilot stop condition, area planning |
| Cost per drop | Carrier cost ÷ drops, per carrier and area | Carrier choice, pricing |
| Failed-delivery rate | Failed deliveries ÷ dispatched orders, by cause | Delivery fee review |
| Brand orders and revenue | Orders, value, fees, by day and area | Brand dashboard, statements |

**Rules**

- `RPT-01` Quality scores for a month are frozen once payouts for that month run; corrections appear in the next month.
- `RPT-02` Pilot stop conditions are shown against their thresholds: under 3 orders per stockist per day after 8 weeks, on-time packing under 95% for two months running, fewer than 3 committed anchor brands.
- `RPT-03` Reports never read other modules' tables directly; they are built only from published events.

**Acceptance:** replaying the full event history rebuilds every report table exactly.

## Build sequence, milestones and definition of done

Build in this order. Each milestone ends with something that runs end to end on seed data, so progress can be checked by using it.

1. **Foundations:** module 0 (repo, shared types, outbox, settings, auth, CI, local setup) and Business settings.
2. **Brands and stockists exist:** Identity (1), Catalogue (2), and the approval screens of the Ops console (12). *Check: a brand and a stockist can be approved.*
3. **Stock is accurate:** Inventory (3) and the `apply`, `receive` and `count` screens of the Stockist app (13), plus the `stock` feature of the Brand portal (11). *Check: stock sent by a brand is scanned in and shows correctly by batch.*
4. **Customers can order:** Orders (4), Payments collection and refunds (7), Storefront (10). *Check: a test customer pays for an order from a brand's link.*
5. **Orders get packed and picked up:** Routing and dispatch (5), Delivery with the fake adapter and manual booking (6), `pack` and `handover` screens (13), `dispatch` and `exceptions` in the Ops console (12). *Check: a paid order is assigned, packed and marked picked up.*
6. **Everyone is told:** Notifications (8). *Check: each event produces its messages.*
7. **Shopify brands join:** Shopify integration (9) and the `shopify` feature of the Brand portal (11). *Check: a development-store order is fulfilled end to end.*
8. **Money closes the loop:** brand statements, plan billing, stockist earnings and payouts (7), `billing` and `earnings` screens. *Check: one simulated month produces correct statements and payouts.*
9. **Measure the pilot:** Reporting (14) and the `pilot` dashboard (12).
10. **Real carriers:** live Porter, Borzo and Shadowfax adapters as API access is granted.

**Definition of done for every module**

- [ ] Data model, API, events and every listed rule implemented
- [ ] Every rule ID appears in a code comment and in at least one test
- [ ] Every public class, function and endpoint has a KDoc or TSDoc comment
- [ ] Module README written: purpose, data, API, events, rules, how to test
- [ ] OpenAPI spec updated and the TypeScript client regenerated
- [ ] Unit and integration tests pass in CI; no lint errors
- [ ] No hard-coded prices, limits or thresholds; all read from Business settings
- [ ] A short demo note in the pull request showing the milestone check working

## Open decisions Claude Code must not guess

These are business or legal choices. Build so each can be switched by setting or interface, leave a clearly marked `TODO(decision: ...)` comment, and ask before choosing.

| Decision | Where it matters | How to build meanwhile |
| --- | --- | --- |
| Who collects Storefront payments: the network's gateway account, or each brand's own | Payments (`PAY-07`), GST treatment | `PaymentGateway` interface with both modes behind a setting |
| GST treatment as a possible e-commerce operator (tax collected at source) | Payments, invoices | Keep tax lines as separate ledger accounts; no tax logic hard-coded |
| Final prices for both plans, fees and stockist pay | Business settings | Use the seeded values; never in code |
| Auto-reship value limit for damaged items | Orders (`ORD-07`) | Setting `support.autoReshipLimit` with no default; auto-reship off until set |
| Write-off approval limit | Ops console (`OPS-02`) | Setting `ops.writeOffApprovalLimit` with no default; admin approval for every write-off until set |
| Which carriers grant API access, and when | Delivery (`DLV-05`) | Manual booking recorded through the adapter until access is granted |
| Shopify app listing: public App Store or custom app per brand at first | Shopify integration | Build as a public app; installation method decided later |

When in doubt, prefer the option that keeps money correct, stock correct and brand data separate.
