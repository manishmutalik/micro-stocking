# Hosted demo on Render

`render.yaml` describes a demo environment on Render's free tier (Singapore region). It deploys
from `main`: every merged PR goes live. The production target is still AWS Mumbai (`infra/`).

| Resource                                   | Type                  | Notes                                                                                           |
| ------------------------------------------ | --------------------- | ----------------------------------------------------------------------------------------------- |
| micro-stockist-db                          | Postgres 16 + PostGIS | Free plan expires 30 days after creation. Upgrade to `basic-256mb` ($6/month) to keep the data. |
| micro-stockist-redis                       | Key Value             | Free, not persisted.                                                                            |
| micro-stockist-api                         | Backend (Docker)      | Spring profile `demo`: seed data, OTPs shown on screen, dev ops sign-in. JVM tuned for 512 MB.  |
| micro-stockist-storefront / -brands / -ops | Next.js               | Free web services.                                                                              |
| micro-stockist-app                         | Static site           | Stockist app's web build.                                                                       |
| micro-stockist-shopify                     | Node                  | Shopify app (step 7). Idle until a Shopify Partner app points at it.                            |

Free web services sleep after 15 idle minutes; the first request after that takes a minute or more
(the backend longest). Catalogue images live in `/tmp` and reset on each deploy until S3 arrives.

## Values to fill in after the first sync

Render may add a suffix to a service's URL, so these are set by hand (marked `sync: false`):

- `micro-stockist-api`: `MICROSTOCK_CORS_ALLOWED_ORIGINS` = the stockist app's URL
- storefront, brands, ops: `BACKEND_URL` = the API's URL
- brands: `STOREFRONT_URL` = the storefront's URL
- stockist app: `EXPO_PUBLIC_BACKEND_URL` = the API's URL (build time, so redeploy after setting it)
- shopify: `BACKEND_URL` = the API's URL; `SHOPIFY_APP_URL` = its own URL. `SHOPIFY_API_KEY` and
  `SHOPIFY_API_SECRET` come from the Shopify Partner dashboard once the app is created
- `micro-stockist-api`: `SHOPIFY_API_KEY` and `SHOPIFY_API_SECRET` (same client ID and secret, used to
  renew Shopify's expiring tokens), `SHOPIFY_APP_URL` (the shopify
  service's URL) and `SHOPIFY_INSTALL_URL` (the app's install link). `MICROSTOCK_SHOPIFY_APP_SECRET`
  is generated and shared with the shopify service automatically

Until a real store is connected the backend talks to a fake Shopify. Set
`MICROSTOCK_SHOPIFY_ADMIN=http` on the API only when a development store is installed (see
`apps/shopify-app/README.md`).

## Demo only

The `demo` profile turns on dev sign-in. Anyone with the ops console link can sign in as a seeded
staff member, so never load real brand or stockist data into this environment.
