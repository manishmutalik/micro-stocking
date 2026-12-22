# Ops console (Module 12)

The internal web app where the operations team runs approvals, dispatch, exceptions, money and settings.

**Status:** sign-in and `approvals` (step 2), `exceptions` (O1) and `dispatch` (O3) (step 5) are
built. `finance` is step 8. The map and settings features arrive in step 9.

**Stack:** Next.js (App Router), TypeScript (strict), Tailwind CSS v4 with the shared tokens,
generated `@microstock/api-client`.

## Layout

One folder per feature under `features/`, with its components, hooks and API calls together.

| Folder                    | What                                                            |
| ------------------------- | --------------------------------------------------------------- |
| `app/`                    | Routes (App Router)                                             |
| `features/system-status/` | Backend status card on the home page                            |
| `features/auth/`          | Staff sign-in (Google Workspace; dev sign-in locally)           |
| `features/approvals/`     | Approvals queue and document review (design O4)                 |
| `features/exceptions/`    | Exceptions inbox by urgency with suggested fixes (O1)           |
| `features/dispatch/`      | Dispatch board: slots, trip columns, carrier shares (O3)        |
| `features/finance/`       | Statements, stockist pay, payout runs, billing switches, ledger |
| `features/shell/`         | Sidebar                                                         |
| `lib/session.ts`          | Staff token in an httpOnly cookie; typed backend client         |

## Run

```bash
pnpm --filter @microstock/ops-console dev   # http://localhost:3002
```

| Variable           | What                                                                                                                               |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------- |
| `BACKEND_URL`      | Backend base URL (default `http://localhost:8080`)                                                                                 |
| `GOOGLE_CLIENT_ID` | Shows "Sign in with Google"; the backend must have the same client ID (IDN-05)                                                     |
| `OPS_DEV_SIGN_IN`  | `true` shows a development sign-in for seeded staff (`ops@microstock.example`); the backend accepts it only in its `local` profile |

## Approvals (design O4)

Tabs for stockists and brands; the queue shows "n of m checks". Each document opens in a new tab
through `/documents/...`, which fetches it with the staff token; the backend audits every view
(IDN-04), so documents are never loaded as background thumbnails. "Approve" and "Reject" (with a
reason the applicant sees) act on one check; "Activate stockist" or "Verify brand" appears once every
check is approved (IDN-02, CAT-02). Every decision sends a reason (OPS-01).

Microsoft Entra sign-in is supported by the backend; its button is added when the first ops team
uses Microsoft accounts (`TODO(decision: which SSO provider the ops team uses)`).

## Finance (step 8)

`/finance` lists brand statements and stockist pay. Payout runs and the switches (who collects payments, GST
e-commerce operator, tax rates) need an admin and a reason (OPS-01).

## Checks

```bash
pnpm --filter @microstock/ops-console lint
pnpm --filter @microstock/ops-console typecheck
pnpm --filter @microstock/ops-console build
```
