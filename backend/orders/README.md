# Orders (module 4)

**Purpose:** carts and orders from both plans, their prices and fees, and the order life cycle from
placed to delivered.

**Status:** build step 4 in progress. Storefront carts and delivery quotes are done; checkout,
orders, customers and tracking follow in the same step.

## Data

| Table        | What                                                                                  |
| ------------ | ------------------------------------------------------------------------------------- |
| `carts`      | One Storefront cart for one brand (`ORD-01`); `OPEN` until checked out                 |
| `cart_lines` | SKU and quantity only: prices are read from the catalogue when the cart is priced      |

## API

| Endpoint                          | Who        | Does                                                                   |
| --------------------------------- | ---------- | ---------------------------------------------------------------------- |
| `POST /api/v1/storefront/{slug}/cart` | Storefront | Creates a cart for one verified brand's store                          |
| `GET /api/v1/carts/{id}`          | Storefront | The cart, priced now                                                   |
| `PATCH /api/v1/carts/{id}`        | Storefront | Replaces the lines (quantity 0 removes)                                |
| `POST /api/v1/carts/{id}/quote`   | Storefront | Items, delivery fee by the brand's policy, express option, total, and serviceability for a location |

Carts need no sign-in: the cart ID (UUIDv7) is only known to the customer's browser.

## Rules

- `ORD-01` a cart holds one brand's SKUs only (`CartService.validLines`).
- `ORD-03` delivery fee `fees.deliveryPerOrder`, paid per the brand's policy (`CAT-04`); orders under
  `delivery.smallOrderThreshold` always show a customer fee (`Pricing.price`). `DSP-05` (combined
  drops) arrives with dispatch in step 5.
- `ORD-04` same-day window `delivery.sameDayWindow` or express for `delivery.expressFee`; an
  address outside every open area is refused at quote time (`CartService.quote`).
- The same-day cut-off is the window start until `dispatch.planLeadMinutes` is agreed
  (`TODO(decision: dispatch.planLeadMinutes)`).

## Test

```bash
./gradlew :orders:test                    # pricing rules
./gradlew :app:test --tests '*CartsIT'    # carts and quotes end to end
```
