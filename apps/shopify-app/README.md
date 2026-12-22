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

On a store's first visit the app swaps the session token for an offline access token (token
exchange) and sends it to the backend, which keeps it encrypted. The brand then links the store to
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

1. Create the app in a Shopify Partner account and note its client ID and secret.
2. Put the client ID in `shopify.app.toml`, the real address in `application_url`, then run
   `shopify app deploy` (Shopify CLI) to push scopes and webhook subscriptions.
3. Set the four Shopify variables on the Render service and the backend.
4. Ask Shopify for protected customer data access (orders contain names and addresses) in the
   Partner dashboard; order webhooks are not delivered without it.
5. The backend still uses a fake Shopify until `MICROSTOCK_SHOPIFY_ADMIN=http` is set on it.
6. Install on a development store, then link it from the brand portal's Shopify page.
