# 0018. Shopify integration: a thin app, all logic in the backend, fake Shopify until a store exists

- Status: Accepted
- Date: 2026-12-21
- Rules: SHP-01 to SHP-05, BRP-01, BRP-02, ORD-04, OPS-01

## Context

Step 7 builds module 9 for Fulfil-plan brands: a Shopify app the brand installs, and a backend module
that imports their paid orders, sends stock and tracking back, and offers same-day delivery at
Shopify's checkout. No Shopify Partner account or development store exists yet, so everything must be
buildable and testable without real Shopify credentials.

## Decision

1. **Thin app, fat backend.** `apps/shopify-app` is a small Node server using `@shopify/shopify-api`
   (session tokens, token exchange, webhook signatures) and serves one settings page with App Bridge
   and Polaris web components from Shopify's CDN. It checks every request is from Shopify (SHP-01) and
   passes it to `backend/integration-shopify` with a shared secret. Shopify's React Router app template
   was not used: it brings its own database for sessions and a second place for logic, while every
   decision here needs network data (stock, areas, orders) that lives in the backend.
2. **Shopify-managed install and token exchange.** No OAuth redirect: on a store's first visit the app
   swaps the session token for an offline access token and hands it to the backend, which keeps it
   encrypted (`DocumentCipher`); uninstalling wipes it (SHP-05). The token is the **expiring** kind
   (about an hour) with a refresh token: Shopify answers 403 to non-expiring tokens for apps created
   since 1 April 2026. `ShopAccessor` renews it 5 minutes before it expires (`client_id`,
   `client_secret`, `refresh_token` to `/admin/oauth/access_token`) and stores the rotated refresh token
   in its own transaction. A refused renewal, or an old non-expiring token, sets `needsToken` and the
   app fetches a new pair the next time the store opens it.
3. **Brand linked by a one-time code.** Installing only creates a `PENDING_LINK` shop. The brand makes
   a code in the brand portal and pastes it in the app, so a store can never attach itself to someone
   else's brand. Codes last `shopify.linkCodeValidMinutes`.
4. **Variants matched to products** by barcode, then by SKU code, on install and on "read products
   again"; the brand fixes the rest (SHP-02). Several variants may point at one product (for example a
   gift pack); each then shows that product's full stock.
5. **Orders.** `orders/create` and `orders/paid` are screened in a fixed order: not cancelled, paid,
   INR, shippable, address in India with a location, every item matched, price matches, phone. Accepted
   orders are imported as network orders (`channel = FULFIL`, customer keyed by the Shopify customer,
   not a network account). Anything else stays with the brand to ship and is listed with the reason
   (SHP-03). Webhook IDs and the Shopify order ID are both unique, so a repeated webhook creates
   nothing (SHP-04). Cash on delivery orders arrive unpaid and stay with the brand.
6. **Who pays.** The shopper pays the brand on Shopify. The brand is charged the network delivery fee
   per order (plus the express fee for express), as on the Fulfil plan.
7. **Stock and tracking go back through a retry queue** (`shopify_tasks`). Stock per city is pushed to
   a Shopify location "Same-day delivery · {City}", `shopify.stockSyncDelayMinutes` after a change,
   less `shopify.stockBuffer`. Pickup creates a fulfilment with our tracking link; delivery or failure
   adds an event. Failures retry every `shopify.syncRetryMinutes` up to `shopify.syncMaxAttempts`
   tries, then go to the brand's sync log and the ops exceptions inbox.
8. **Checkout delivery options by PIN code.** Shopify's carrier-service request carries no map
   location, so areas get a `postcodes` list (editable on the area) and rates are offered only when
   every item is matched and one open area at that PIN code holds all of it. Prices are the brand's
   own or the network's fees.
9. **Fake Shopify by default.** `FakeShopifyAdmin` (`microstock.shopify.admin=fake`) records calls and
   serves the brand's products as variants plus a "Gift wrap" variant, so tests, local runs and the
   demo work without a store. `http` talks to the Admin GraphQL API (2026-10).
10. **Privacy webhooks.** `shop/redact` forgets the shop; customer data requests and redactions are
    logged and raised to ops, who answer them by hand for now.

## Consequences

- To go live: a Shopify developer account, the app created in the Dev Dashboard, protected customer
  data access, and the variables in `docs/hosting-render.md` (steps in `apps/shopify-app/README.md`).
  After linking, the backend subscribes the store to its order and uninstall webhooks itself, so no
  configuration deploy with Shopify's CLI is needed.
- Areas need their PIN codes filled in before checkout shows our delivery options there. The seed
  gives Baner 411045; ops can set others through `PATCH /api/v1/areas/{id}` (no console field yet).
- Customers of imported orders also get the network's WhatsApp/SMS order messages in the brand's name
  (notifications treat every order alike). Whether Fulfil brands want that is an open decision.
- Whether the app is listed in the Shopify App Store or installed per brand is still open; it is built
  as a public app so either works.
