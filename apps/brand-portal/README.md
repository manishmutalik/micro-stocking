# Brand portal (Module 11)

The self-serve web app where brands sign up, manage products and stock, and see orders and statements.

**Status:** phone sign-in and the `onboarding` feature (sign-up, documents, plan choice, verification
status) are built (step 2), and `stock` (step 3). `billing` (B6) is step 8. The catalogue,
storefront, orders and team features arrive in later steps.

**Stack:** Next.js (App Router), TypeScript (strict), Tailwind CSS v4 with the shared tokens,
generated `@microstock/api-client`, React Hook Form with Zod.

## Layout

One folder per feature under `features/`, with its components, hooks and API calls together.

| Folder                    | What                                                              |
| ------------------------- | ----------------------------------------------------------------- |
| `app/`                    | Routes (App Router)                                               |
| `features/system-status/` | Backend status card on the home page                              |
| `features/auth/`          | Phone OTP sign-in (brand users sign in like stockists, ADR 0013)  |
| `features/onboarding/`    | Sign-up wizard (design B2) and verification status                |
| `features/stock/`         | Stock by batch, send stock with QR carton labels, return requests |
| `features/billing/`       | Plan, weekly statements, printable statement and invoice (B6)     |
| `features/shell/`         | Top navigation                                                    |
| `lib/session.ts`          | Token in an httpOnly cookie; typed backend client                 |

## Run

```bash
pnpm --filter @microstock/brand-portal dev   # http://localhost:3001
```

| Variable         | What                                                                        |
| ---------------- | --------------------------------------------------------------------------- |
| `BACKEND_URL`    | Backend base URL (default `http://localhost:8080`)                          |
| `STOREFRONT_URL` | Public Storefront base for the store link (default `http://localhost:3000`) |

In local development the backend echoes the OTP, and the sign-in form shows it (no SMS until step 6).

## Onboarding (design B2)

1. `/sign-in`: mobile number and code. A phone with a brand goes to `/onboarding`; a new one to `/sign-up`.
2. `/sign-up`: Business details → Documents → Plan. The form checks GSTIN, FSSAI, IFSC and account
   number formats with the same messages as the backend (BRP-04). Answers are kept in the browser while
   typing, except the bank account number. Plan prices come from `GET /api/v1/plans` (Business settings);
   the plan descriptions use only facts from the handover.
3. Submit creates the brand (`POST /api/v1/brands`), refreshes the token so it carries the brand, and
   uploads the three documents.
4. `/onboarding`: the three checks with their status, reasons for rejections with a re-upload button,
   and the store link once ops verify the brand (CAT-02).

## Stock (step 3)

1. `/stock`: every product with total and sellable units and its status (Low in an area, Expiring).
   Click a product to see each batch at each stockist with its expiry, and request a return.
   Deliveries show "On the way" or "Received" (with issues, if any).
2. `/stock/send`: product, units, units per carton, batch and expiry. "Suggest split" spreads the units
   across stockists; expiry dates under `shelfLife.minMonthsAtReceiving` (3 months) away are refused (INV-02).
3. `/stock/labels`: one printable QR label per carton for the stockist to scan.

## Billing (step 8)

`/billing` shows the plan, this week so far and every weekly statement; `/billing/{statementId}` is the
printable statement with its invoice and orders. The wording follows who collects the payments: "Net payout"
when we do, "To pay" when the brand does.

## Checks

```bash
pnpm --filter @microstock/brand-portal lint
pnpm --filter @microstock/brand-portal typecheck
pnpm --filter @microstock/brand-portal build
```
