-- Module 4 (orders), build step 4: Storefront carts. brand_id and sku_id refer to catalogue rows by
-- ID only: modules never join across each other's tables (ADR 0001). Every table carries city_id (ADR 0009).

-- ORD-01: a Storefront cart belongs to exactly one brand.
CREATE TABLE carts (
    id         uuid PRIMARY KEY,
    city_id    uuid        NOT NULL,
    brand_id   uuid        NOT NULL,
    status     text        NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CHECKED_OUT')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX carts_brand_idx ON carts (brand_id);

-- Quantities only: prices are read from the catalogue at quote time and frozen on the order (ORD-05).
CREATE TABLE cart_lines (
    cart_id  uuid    NOT NULL REFERENCES carts (id) ON DELETE CASCADE,
    city_id  uuid    NOT NULL,
    sku_id   uuid    NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    position integer NOT NULL,
    PRIMARY KEY (cart_id, sku_id)
);
