# Micro-Stocking Network

A same-day delivery service sold only to brands: stock is held by verified home stockists and
delivered by third-party carriers. This monorepo holds the backend, the web and mobile apps and
their shared packages. What to build, module by module, is in [`docs/handover.md`](docs/handover.md).

## Quick start

Requirements: Docker, Node 22.18+ with pnpm 10 (`corepack enable`), Java 21 (only to work on the
backend outside Docker).

```bash
pnpm install
pnpm dev
```

`pnpm dev` runs `docker compose up` (Postgres with PostGIS, Redis, fake carrier, fake payment
gateway and the backend with seed data), waits until everything is healthy, then starts every app:

| What                                | URL                                                                               |
| ----------------------------------- | --------------------------------------------------------------------------------- |
| Backend API                         | http://localhost:8080 (status: `/api/v1/system/status`, docs: `/swagger-ui.html`) |
| Storefront (Module 10)              | http://localhost:3000                                                             |
| Brand portal (Module 11)            | http://localhost:3001                                                             |
| Ops console (Module 12)             | http://localhost:3002                                                             |
| Shopify app shell (Module 9)        | http://localhost:3003                                                             |
| Stockist app, Expo web (Module 13)  | http://localhost:8081                                                             |
| Fake carrier / fake payment gateway | http://localhost:4010 / http://localhost:4020                                     |

Seed data: 1 city (Pune), 1 area (Baner), 3 stockists, 3 brands, 20 SKUs. Each app's home page
shows "Backend connected" with these counts.

Get a token for any role locally (the endpoint exists only in the `local` profile):

```bash
curl -s -X POST localhost:8080/dev/tokens -H 'content-type: application/json' -d '{"roles":["admin"]}'
```

## Layout

```text
backend/        Kotlin + Spring Boot modular monolith (Gradle multi-project)
apps/           storefront, brand-portal, ops-console (Next.js), stockist-app (Expo), shopify-app
packages/       api-client (generated), ui (design system), config (ESLint, TypeScript, Prettier)
tools/          fake-carrier, fake-payment (local stand-ins used by docker compose)
infra/          Terraform for AWS (later)
docs/           handover, decision records, design system, open decisions
```

## Everyday commands

```bash
pnpm lint | pnpm typecheck | pnpm test | pnpm build     # all JS/TS packages (Turborepo)
pnpm format                                              # Prettier
pnpm api:generate                                        # regenerate the TypeScript API client
cd backend && ./gradlew test ktlintCheck detekt          # backend tests and lint
```

CI (`.github/workflows/ci.yml`) runs all of these on every pull request and checks that generated
files (OpenAPI spec, API client, design tokens CSS) are committed and up to date.

## How the code is organised

- Business rules carry their handover rule ID (for example `INV-04`) in a comment above the code
  that enforces them and in the name of the test that proves them.
- No prices, limits or thresholds in code: they are Business settings in the `settings` table,
  seeded with the handover's starting values and editable by admins (OPS-01, OPS-02).
- Money is integer paise everywhere (PAY-01). Every table carries `city_id`.
- Each module and app has its own README. Design choices are in [`docs/decisions/`](docs/decisions/README.md).
- Choices the code must not guess are tracked in [`docs/open-decisions.md`](docs/open-decisions.md).

## Build progress

| Step | Scope                                                                  | Status      |
| ---- | ---------------------------------------------------------------------- | ----------- |
| 1    | Foundations: module 0, Business settings, CI, local setup, app shells  | Done        |
| 2    | Brands and stockists exist: Identity, Catalogue, Ops approvals         | Done        |
| 3    | Stock is accurate: Inventory, stockist receive and count, brand stock  | Done        |
| 4    | A customer can order: Storefront, checkout, demo payment, tracking     | Done        |
| 5    | Orders move: dispatch, delivery, packing and handover                  | Done        |
| 6    | Everyone is told: notifications                                        | Done        |
| 7    | Shopify app for Fulfil brands                                          | Done        |
| 8    | Money closes the loop: statements, plan billing, stockist pay, payouts | This branch |
