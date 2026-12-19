-- Module 4 (orders), build step 4: customers per brand, orders, their lines, status history and
-- customer-reported issues. IDs of other modules' rows (brands, SKUs, stockists, areas, payments,
-- reservations) are kept without foreign keys (ADR 0001). Money is integer paise (PAY-01).

-- ORD-06: a customer record belongs to one brand. The same person ordering from two brands is two
-- customers, and no brand ever sees another brand's customers.
CREATE TABLE customers (
    id         uuid PRIMARY KEY,
    city_id    uuid        NOT NULL,
    brand_id   uuid        NOT NULL,
    user_id    uuid        NOT NULL,
    phone      text        NOT NULL,
    name       text,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (brand_id, user_id)
);

CREATE TABLE customer_addresses (
    id          uuid PRIMARY KEY,
    city_id     uuid        NOT NULL,
    brand_id    uuid        NOT NULL,
    customer_id uuid        NOT NULL REFERENCES customers (id),
    flat        text        NOT NULL,
    building    text        NOT NULL,
    landmark    text,
    location    geography(Point, 4326) NOT NULL,
    area_id     uuid        NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX customer_addresses_customer_idx ON customer_addresses (customer_id, created_at DESC);

-- Order states (handover module 4): PLACED → PAID → ASSIGNED → PACKED → PICKED_UP → DELIVERED, or
-- CANCELLED, FAILED_DELIVERY, RESCHEDULED, REFUNDED. ORD-05: fees and settings are frozen here.
CREATE TABLE orders (
    id                          uuid PRIMARY KEY,
    city_id                     uuid        NOT NULL,
    brand_id                    uuid        NOT NULL,
    channel                     text        NOT NULL CHECK (channel IN ('STOREFRONT', 'FULFIL')),
    cart_id                     uuid UNIQUE REFERENCES carts (id),
    customer_id                 uuid        NOT NULL REFERENCES customers (id),
    address_id                  uuid        NOT NULL REFERENCES customer_addresses (id),
    area_id                     uuid        NOT NULL,
    stockist_id                 uuid,
    reservation_id              uuid,
    delivery_option             text        NOT NULL CHECK (delivery_option IN ('SAME_DAY', 'EXPRESS')),
    slot_date                   date        NOT NULL,
    window_start                time        NOT NULL,
    window_end                  time        NOT NULL,
    status                      text        NOT NULL CHECK (status IN ('PLACED', 'PAID', 'ASSIGNED', 'PACKED', 'PICKED_UP',
                                    'DELIVERED', 'CANCELLED', 'FAILED_DELIVERY', 'RESCHEDULED', 'REFUNDED')),
    items_paise                 bigint      NOT NULL CHECK (items_paise > 0),
    customer_delivery_fee_paise bigint      NOT NULL CHECK (customer_delivery_fee_paise >= 0),
    brand_delivery_fee_paise    bigint      NOT NULL CHECK (brand_delivery_fee_paise >= 0),
    express_fee_paise           bigint      NOT NULL CHECK (express_fee_paise >= 0),
    total_paise                 bigint      NOT NULL CHECK (total_paise > 0),
    applied_settings            jsonb       NOT NULL,
    delivery_fee_policy         text        NOT NULL,
    tracking_token              text        NOT NULL UNIQUE,
    instructions                text,
    placed_at                   timestamptz NOT NULL DEFAULT now(),
    paid_at                     timestamptz,
    updated_at                  timestamptz NOT NULL DEFAULT now(),
    CHECK (total_paise = items_paise + customer_delivery_fee_paise + express_fee_paise)
);
CREATE INDEX orders_brand_idx ON orders (brand_id, placed_at DESC);

CREATE TABLE order_lines (
    id               uuid PRIMARY KEY,
    city_id          uuid    NOT NULL,
    order_id         uuid    NOT NULL REFERENCES orders (id),
    sku_id           uuid    NOT NULL,
    name             text    NOT NULL,
    pack_size        text    NOT NULL,
    unit_price_paise bigint  NOT NULL CHECK (unit_price_paise > 0),
    quantity         integer NOT NULL CHECK (quantity > 0),
    line_total_paise bigint  NOT NULL,
    position         integer NOT NULL,
    CHECK (line_total_paise = unit_price_paise * quantity)
);
CREATE INDEX order_lines_order_idx ON order_lines (order_id, position);

CREATE TABLE order_status_history (
    id       uuid PRIMARY KEY,
    city_id  uuid        NOT NULL,
    order_id uuid        NOT NULL REFERENCES orders (id),
    status   text        NOT NULL,
    note     text,
    at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_status_history_order_idx ON order_status_history (order_id, at);

-- Tracking page self-service (ORD-07): what went wrong, an optional photo, and what happened next.
CREATE TABLE order_issues (
    id                 uuid PRIMARY KEY,
    city_id            uuid        NOT NULL,
    order_id           uuid        NOT NULL REFERENCES orders (id),
    kind               text        NOT NULL CHECK (kind IN ('DAMAGED', 'MISSING', 'WRONG_ITEM', 'LATE')),
    note               text,
    photo              bytea,
    photo_content_type text,
    resolution         text        NOT NULL CHECK (resolution IN ('DELIVERY_FEE_REFUNDED', 'RESHIP', 'OPS_REVIEW')),
    created_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_issues_order_idx ON order_issues (order_id);
