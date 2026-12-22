# integration-shopify (module 9: Shopify, backend part)

**Purpose:** connects Fulfil-plan brands' Shopify stores. Paid Shopify orders become network orders;
stock per city and tracking go back to Shopify; Shopify's checkout offers our same-day and express
delivery. The Shopify-facing app is `apps/shopify-app`; decisions are in ADR 0018.

**Status:** build step 7 done. Talks to a fake Shopify (`microstock.shopify.admin=fake`) until a real
store is connected.

## Data it owns

| Table | What |
| --- | --- |
| `shopify_shops` | One row per install: domain, brand once linked, status (`PENDING_LINK`, `ACTIVE`, `INACTIVE`), encrypted access token with its expiry and encrypted refresh token (renewed by `ShopAccessor`), checkout delivery options, carrier service ID |
| `shopify_link_codes` | One-time codes a brand makes to link a store |
| `shopify_locations` | The Shopify location created per city ("Same-day delivery · Pune") |
| `shopify_variants` | The store's variants as last read |
| `shopify_sku_map` | Variant → product, and how it was matched (`BARCODE`, `SKU_CODE`, `BRAND`) (SHP-02) |
| `shopify_order_links` | Shopify order → network order, or left to the brand with the reason; tracking sent so far |
| `shopify_webhooks` | Webhook IDs already handled (SHP-04) |
| `shopify_tasks` | Writes to Shopify waiting or retrying (stock, fulfilment, events, carrier set-up) |
| `shopify_sync_log` | What happened, shown to the brand; failures also go to the ops inbox |

## Endpoints

- `/api/v1/shopify/app/**`: only for `apps/shopify-app`, which proves itself with
  `X-Microstock-App-Secret` (installs, webhooks, rates, the in-Shopify settings screen).
- `/api/v1/brands/{brandId}/shopify/**`: the brand portal's Shopify page (BRP-01).

## Events

Listens to `Stock*` events (stock push, after `shopify.stockSyncDelayMinutes`) and
`OrderStatusChanged` (pickup → fulfilment with tracking link; delivered / failed → fulfilment event).
Uses `OrdersApi.importOrder`, `InventoryApi.availabilityInCity`, `CatalogueApi`, `AreaLocator`.

## Settings

`shopify.stockBuffer`, `shopify.stockSyncDelayMinutes`, `shopify.syncMaxAttempts`,
`shopify.syncRetryMinutes`, `shopify.linkCodeValidMinutes` (Business settings). Fees come from
`fees.deliveryPerOrder` and `delivery.expressFee`.

Configuration (`microstock.shopify.*`): `api-secret` (Shopify client secret, checks webhook and rate
signatures again), `app-secret`, `app-url`, `admin` (`fake` | `http`), `api-version`,
`tracking-base-url`, `install-url`, `sync-interval`.
