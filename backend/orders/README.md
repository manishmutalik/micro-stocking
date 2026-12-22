# Orders (module 4)

**Purpose:** carts and orders from both plans, their prices and fees, and the order life cycle from
placed to delivered.

**Status:** build step 4 done for the Storefront plan: carts, quotes, checkout, customers, orders,
tracking and issue reports. Step 5: dispatch chooses the stockist (orders no longer store one,
ADR 0016), and dispatch and delivery events move the order through `ASSIGNED`, `PACKED`, `PICKED_UP`,
`DELIVERED` or `FAILED_DELIVERY` (`OrderDispatchHandler`). Ops can cancel and refund an order or refund
its delivery fee (`POST /api/v1/orders/{id}/cancel`, `/refund-delivery-fee`, reason required, OPS-01).
Issues that need a person go to the exceptions inbox. Same-day orders close
`dispatch.planLeadMinutes` before the window starts (DSP-04). Fulfil-plan orders from Shopify arrive
in step 7. Step 8: `OrderBillingFacade` tells payments what each delivered order is worth.

## Data

| Table        | What                                                                                  |
| ------------ | ------------------------------------------------------------------------------------- |
| `carts`      | One Storefront cart for one brand (`ORD-01`); `OPEN` until checked out                 |
| `cart_lines` | SKU and quantity only: prices are read from the catalogue when the cart is priced      |
| `customers`, `customer_addresses` | A brand's own customer (`ORD-06`), keyed by brand and phone user, and their delivery points |
| `orders`, `order_lines` | Frozen prices, fees, applied settings (`ORD-05`), slot, tracking token          |
| `order_status_history`, `order_issues` | Every status change; issues reported from the tracking page (`ORD-07`) |

## API

| Endpoint                          | Who        | Does                                                                   |
| --------------------------------- | ---------- | ---------------------------------------------------------------------- |
| `POST /api/v1/storefront/{slug}/cart` | Storefront | Creates a cart for one verified brand's store                          |
| `GET /api/v1/carts/{id}`          | Storefront | The cart, priced now                                                   |
| `PATCH /api/v1/carts/{id}`        | Storefront | Replaces the lines (quantity 0 removes)                                |
| `POST /api/v1/carts/{id}/quote`   | Storefront | Items, delivery fee by the brand's policy, express option, total, and serviceability for a location |

| `POST /api/v1/carts/{id}/checkout` | Customer (phone OTP) | Places the order, holds stock (`INV-04`), starts the payment; repeat calls return the same order |
| `GET /api/v1/storefront/{slug}/me` | Customer | Saved phone and address for a returning customer |
| `GET /api/v1/tracking/{token}`    | Anyone with the link | Tracking page (`STF-05`) |
| `POST /api/v1/tracking/{token}/reschedule`, `/instructions`, `/issues` | Anyone with the link | Change the day, rider instructions, report an issue with a photo |
| `GET /api/v1/brands/{id}/orders`  | Brand user | The brand's orders, newest first |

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

- `ORD-02` prepaid only: an order is `PLACED` until `PaymentCaptured`, then `PAID`. If the stock
  hold lapses first (`StockReleased`), the order is cancelled and a late payment is refunded
  (`OrderLifecycleHandler`).
- `ORD-05` prices, fees and the settings used are copied onto the order at checkout.
- `ORD-07` a late delivery refunds the delivery fee; a damaged item with a photo reships under
  `support.autoReshipLimit` (no value yet, so off); everything else goes to ops review.
- The stockist is the one in the area with the most of the ordered stock until dispatch exists
  (`TODO(step 5)`).

## Test

```bash
./gradlew :orders:test                    # pricing rules
./gradlew :app:test --tests '*CartsIT'    # carts and quotes end to end
./gradlew :app:test --tests '*CheckoutIT' # checkout, demo payment, tracking, issues
```
