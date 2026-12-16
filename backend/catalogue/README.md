# catalogue (module 2: brands and products)

**Purpose:** brands and their products: brand sign-up and verification, plan choice and changes,
SKUs with prices and images, and Storefront settings including brand themes.

**Status:** built in step 2.

## Data it owns

| Table | What |
| --- | --- |
| `brands` | Legal and display name, slug, GSTIN, FSSAI licence, contact, bank (name, IFSC, last 4, encrypted account number), plan, pending plan change, status |
| `brand_documents` | One encrypted document per check: GST registration, FSSAI licence, bank account proof |
| `skus` | Name, pack size, MRP and selling price (paise), weight, shelf life, barcode, cold-chain flag, status |
| `sku_images` | Image keys in object storage, in display order |
| `storefront_settings` | Logo, banner, delivery-fee policy (and threshold), current theme version |
| `brand_themes` | Every saved theme version: colours, font, derived CSS tokens, notes |

Images go to `ObjectStorage`; the file-system implementation is used until S3 is set up
(`TODO(infra)`, ADR 0014).

## REST API

| Endpoint | Who | Does |
| --- | --- | --- |
| `POST /api/v1/brands` | brand user without a brand | Signs up a brand with its plan; the caller becomes its admin |
| `GET /api/v1/brands` | ops | Verification queue (`?status=`) |
| `GET /api/v1/brands/{id}` | the brand, ops | Brand with its three checks |
| `PUT`, `GET /api/v1/brands/{id}/documents/{check}` | the brand (upload), ops | Upload or view one document; views are audited |
| `PATCH /api/v1/brands/{id}/verification` | ops | Approve or reject one check, or the brand; needs a reason |
| `POST /api/v1/brands/{id}/plan-change` | brand admin | Request a plan change (CAT-05) |
| `GET`, `POST /api/v1/brands/{brandId}/skus`, `PATCH /api/v1/skus/{id}`, `POST /api/v1/skus/{id}/images` | the brand, ops | SKUs |
| `GET`, `PUT /api/v1/brands/{id}/storefront`, `POST .../storefront/logo`, `POST .../storefront/banner` | the brand | Storefront settings and theme |
| `GET /api/v1/storefront/{slug}` | public | A verified brand's page: its active SKUs and theme tokens |
| `GET /api/v1/plans` | public | Plan prices, read from Business settings |
| `GET /api/v1/catalogue/images/{key}` | public | Product, logo and banner images |

## Public Kotlin API (`com.microstock.catalogue.api`)

`CatalogueApi`: `brand(id)` and `sku(id)` summaries for other modules.

## Events

Published: `BrandApproved`, `BrandPlanChanged`, `SkuCreated`, `SkuUpdated`, `SkuDeactivated`.
Consumed: none.

## Rules implemented

- **CAT-01** SKUs needing a cold chain, or with shelf life under `shelfLife.minMonthsAtInbound`, are
  rejected (422 `SKU_REJECTED` with the reason).
- **CAT-02** a brand is `VERIFIED` only once GST, FSSAI and bank checks are approved; its public page
  returns 404 until then.
- **CAT-03** a Storefront page carries only that brand's active SKUs; there is no cross-brand endpoint.
- **CAT-04** delivery-fee policy is `PASS_TO_CUSTOMER`, `ABSORB` or `ABSORB_ABOVE` a threshold the
  brand sets (enforced in code and by a database check).
- **CAT-05** a verified brand's move from Storefront to Fulfil is scheduled for the first day of the
  next month (in the city's time zone) and applied by `PlanChangeJob`; SKUs are untouched. A pending
  brand's plan changes at once. Fulfil → Storefront is refused for now (`TODO(decision)`).
- **CAT-06** logo, banner, primary and optional accent colour (hex, or suggested from the logo) and one
  approved font; each colour gets a fill, tint and text tone stored as versioned CSS tokens.
- **CAT-07** every text/colour pair reaches 4.5:1; otherwise the nearest readable darker or lighter
  text tone is chosen with a note, or the default theme is used. Layout and checkout are not themable.
- **IDN-03** every brand route is checked: other brands get 404 (`BrandDataIsolationIT`).

## Seed data

Three verified brands (Saffron Hearth, Monsoon Mill, Little Ghee Farm) with approved documents and
20 SKUs; one pending brand, Millet Mornings, with three documents waiting for review.

## Tests

Unit and property: `SkuRulesTest`, `BrandRulesTest`, `BrandThemeDeriverTest` (jqwik: any colour stays
readable), `LogoPaletteTest`. Integration (in `backend/app`): `BrandOnboardingIT`,
`BrandDataIsolationIT`, `StorefrontSettingsIT`, `MilestoneStep2IT`.
