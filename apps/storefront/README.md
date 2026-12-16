# Storefront (Module 10)

The hosted store page a Storefront brand shares on Instagram and WhatsApp, with checkout and order tracking.

**Status:** build step 1 shell. It starts, uses the shared design system (`@microstock/ui`), and
shows whether the backend is reachable with its seed data. The features listed in the handover's
Module 10 section arrive in step 4 (Customers can order).

**Stack:** Next.js (App Router), TypeScript (strict), Tailwind CSS v4 with the shared tokens,
generated `@microstock/api-client`.

## Layout

One folder per feature under `features/`, with its components, hooks and API calls together.

| Folder                    | What                                 |
| ------------------------- | ------------------------------------ |
| `app/`                    | Routes (App Router)                  |
| `features/system-status/` | Backend status card on the home page |

## Run

```bash
pnpm --filter @microstock/storefront dev   # http://localhost:3000
```

Set `BACKEND_URL` if the backend is not on `http://localhost:8080`.

## Checks

```bash
pnpm --filter @microstock/storefront lint
pnpm --filter @microstock/storefront typecheck
pnpm --filter @microstock/storefront build
```
