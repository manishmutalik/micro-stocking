# Ops console (Module 12)

The internal web app where the operations team runs approvals, dispatch, exceptions, money and settings.

**Status:** build step 1 shell. It starts, uses the shared design system (`@microstock/ui`), and
shows whether the backend is reachable with its seed data. The features listed in the handover's
Module 12 section arrive in steps 2, 5 and 9.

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
pnpm --filter @microstock/ops-console dev   # http://localhost:3002
```

Set `BACKEND_URL` if the backend is not on `http://localhost:8080`.

## Checks

```bash
pnpm --filter @microstock/ops-console lint
pnpm --filter @microstock/ops-console typecheck
pnpm --filter @microstock/ops-console build
```
