# Storefront (Module 10)

The hosted store page a Storefront brand shares on Instagram and WhatsApp, with checkout and order tracking.

**Status:** build step 4 in progress. The brand store page, product sheet and page, and cart with
delivery options work against the backend. Checkout, payment and tracking follow.

**Stack:** Next.js (App Router), TypeScript (strict), Tailwind CSS v4 with the shared tokens,
generated `@microstock/api-client`.

## Layout

One folder per feature under `features/`, with its components, hooks and API calls together.

| Folder            | What                                                                           |
| ----------------- | ------------------------------------------------------------------------------ |
| `app/`            | Routes: `/[brandSlug]`, `/[brandSlug]/p/[sku]`, `/[brandSlug]/cart`, `/img/*`  |
| `features/store/` | Store hero, product grid, product sheet, quantity stepper, sticky cart bar     |
| `features/cart/`  | Cart state (backend cart, ID kept in the browser), server actions, cart screen |
| `features/theme/` | Brand theme tokens as inline CSS variables (STF-06)                            |
| `lib/`            | Backend client (server only) and image addresses                               |

## Rules in code

- `STF-01` one brand per page and cart: the cart is created per store and the backend refuses
  another brand's SKU (`ORD-01`).
- `STF-03` every amount shown comes from the backend (cart view and quote). The product sheet shows
  the unit price and the quantity, never a sum made in the browser.
- `STF-04` the store page data is cached for a minute and images for a month.
- `STF-06` the theme is applied server-side in `app/[brandSlug]/layout.tsx`.

## Run

```bash
pnpm --filter @microstock/storefront dev   # http://localhost:3000
```

Set `BACKEND_URL` if the backend is not on `http://localhost:8080`. The local seed has two stores:
<http://localhost:3000/saffron-hearth> and <http://localhost:3000/monsoon-mill>.
`STOREFRONT_DEMO_STORES` (comma-separated slugs) sets which stores the root page lists.

## Checks

```bash
pnpm --filter @microstock/storefront lint
pnpm --filter @microstock/storefront typecheck
pnpm --filter @microstock/storefront build
```
