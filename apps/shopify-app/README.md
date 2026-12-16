# Shopify app (Module 9, Shopify-facing part)

Connects a brand's Shopify store so its orders flow into the network and stock and tracking flow
back (Fulfil plan).

**Status:** build step 1 shell: a small Node server with `/health` and a page showing whether the
backend is reachable. Install and OAuth, SKU mapping, webhooks (SHP-01) and checkout delivery
options are built in step 7 with Shopify's app framework. Whether the app is listed publicly or
installed as a custom app per brand is an open decision; it will be built as a public app.

```bash
pnpm --filter @microstock/shopify-app dev    # http://localhost:3003
pnpm --filter @microstock/shopify-app test
```
