# Shopify app (Module 9, Shopify-facing part)

Connects a Fulfil-plan brand's Shopify store to the network: its paid orders come in as network
orders, and stock and tracking go back to Shopify. Decisions are in
[ADR 0018](../../docs/decisions/0018-shopify-integration.md).

This app is thin. It checks that every request really comes from Shopify (SHP-01) and hands it to
the backend's `integration-shopify` module, which holds all the logic and the store's access token.

| Route                 | What it does                                                                                        |
| --------------------- | --------------------------------------------------------------------------------------------------- |
| `GET /`               | Settings screen shown inside Shopify admin (App Bridge + Polaris web components)                    |
| `GET/POST/PUT /api/*` | The screen's calls. Checked with the Shopify session token, then sent to the backend for that store |
| `POST /webhooks`      | Order, uninstall and privacy webhooks. Signature checked, then passed on unchanged                  |
| `POST /carrier/rates` | Shopify asks for delivery options at checkout (flow 6). Answers "no rates" on any trouble           |
| `GET /health`         | Liveness                                                                                            |

On a store's first visit the app swaps the session token for an expiring offline access token and its
refresh token (token exchange with `expiring: true`; Shopify refuses non-expiring tokens for apps made
since April 2026) and sends both to the backend, which keeps them encrypted and renews the access token
before it expires. If the backend reports `needsToken` (an old token, or a refresh token that ran out),
the app fetches a new pair the next time the store opens it. The brand then links the store to
its account with a code from the brand portal.

## Settings

| Variable                        | Meaning                                                          | Local default              |
| ------------------------------- | ---------------------------------------------------------------- | -------------------------- |
| `SHOPIFY_API_KEY`               | Client ID from the Partner dashboard                             | `local-api-key`            |
| `SHOPIFY_API_SECRET`            | Client secret (same value as the backend's `SHOPIFY_API_SECRET`) | `local-shopify-api-secret` |
| `SHOPIFY_APP_URL`               | This app's public https address                                  | `http://localhost:3003`    |
| `SHOPIFY_SCOPES`                | Optional, comma separated                                        | see `src/config.ts`        |
| `BACKEND_URL`                   | The backend                                                      | `http://localhost:8080`    |
| `MICROSTOCK_SHOPIFY_APP_SECRET` | Shared secret with the backend                                   | `local-shopify-app-secret` |

```bash
pnpm --filter @microstock/shopify-app dev    # http://localhost:3003
pnpm --filter @microstock/shopify-app test
```

## Connecting a real store

Checked against Shopify's docs on 2026-12-22. No Shopify CLI needed: the backend subscribes the
store to its order and uninstall webhooks itself once the store is linked.

1. **Dev Dashboard** ([dev.shopify.com/dashboard](https://dev.shopify.com/dashboard)): sign up for a
   Shopify Partner / developer account (separate from a store account).
2. **Dev store:** Stores → Create store → type **Dev**, plan **Advanced** (third-party calculated
   shipping, which our checkout rates need). Dev stores are password protected and take test orders only.
3. **App:** Apps → Create app → Start from Dev Dashboard, name it "Micro Stockist".
4. **Version** (Versions page), then **Release**:
   - App URL: this service's https address (e.g. `https://micro-stockist-shopify-npqr.onrender.com`),
     embedded in Shopify admin.
   - Scopes: the list in `shopify.app.toml` (`read_products,read_inventory,write_inventory,read_locations,write_locations,read_orders,read_merchant_managed_fulfillment_orders,write_merchant_managed_fulfillment_orders,write_shipping`).
   - Webhooks API version: `2026-10`. Compliance webhooks (customer data request, customer redact,
     shop redact): `{app URL}/webhooks`.
5. **Protected customer data:** app → Settings → Access requests → Protected customer data →
   Manage → name, address, phone → Request access (granted at once for development).
6. **Secrets:** app → Settings → copy Client ID and Client secret. Set `SHOPIFY_API_KEY` (client ID)
   and `SHOPIFY_API_SECRET` on this service, `SHOPIFY_API_KEY`, `SHOPIFY_API_SECRET` and `SHOPIFY_APP_URL` on the API,
   then `MICROSTOCK_SHOPIFY_ADMIN=http` on the API.
7. **Install:** app → Installs → Install app → pick the dev store. Open the app in the store's admin,
   make a connection code on the brand portal's Shopify page and paste it.

`shopify.app.toml` holds the same settings for anyone who prefers `shopify app deploy`.
