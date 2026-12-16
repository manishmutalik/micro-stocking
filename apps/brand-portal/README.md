# Brand portal (Module 11)

The self-serve web app where brands sign up, manage products and stock, and see orders and statements.

**Status:** build step 1 shell. It starts, uses the shared design system (`@microstock/ui`), and
shows whether the backend is reachable with its seed data. The features listed in the handover's
Module 11 section arrive in steps 2, 3, 7 and 8.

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
pnpm --filter @microstock/brand-portal dev   # http://localhost:3001
```

Set `BACKEND_URL` if the backend is not on `http://localhost:8080`.

## Checks

```bash
pnpm --filter @microstock/brand-portal lint
pnpm --filter @microstock/brand-portal typecheck
pnpm --filter @microstock/brand-portal build
```
