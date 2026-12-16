# catalogue (module 2: brands and products)

**Purpose:** brands and their products: brand verification, plan choice, SKUs, prices and images,
and the Storefront page settings.

**Status:** skeleton from build step 1. It owns two tables and seeds three brands with 20 SKUs. The
rest of the module (APIs, documents, images, storefront settings, brand themes, events, CAT-01 to
CAT-07) is built in step 2.

## Data it owns (so far)

| Table | What |
| --- | --- |
| `brands` | Legal and display name, slug, GSTIN, FSSAI licence, plan (`FULFIL`/`STOREFRONT`), status |
| `skus` | Name, pack size, MRP and selling price (paise), weight, shelf life (months), barcode, cold-chain flag, status |

## Seed data

Three fictional, verified brands: Saffron Hearth and Monsoon Mill (Storefront), Little Ghee Farm
(Fulfil), with 7 + 7 + 6 SKUs. Every seed SKU is checked at seed time against
`shelfLife.minMonthsAtInbound` and the no-cold-chain rule (CAT-01).

## Public API, events, rules

None yet (step 2).

## Tests

Covered by `backend/app` integration tests (`FoundationsIT`) until the module has its own logic.
