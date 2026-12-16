-- Module 2 (catalogue): brands and SKUs. Step 1 creates only these tables so the local seed has
-- products; documents, images, storefront settings and themes follow in build step 2.
-- Money columns are integer paise (PAY-01).

CREATE TABLE brands (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    legal_name   text        NOT NULL,
    display_name text        NOT NULL,
    slug         text        NOT NULL UNIQUE,
    gstin        text,
    fssai_licence text,
    plan         text        NOT NULL CHECK (plan IN ('FULFIL', 'STOREFRONT')),
    status       text        NOT NULL CHECK (status IN ('PENDING', 'VERIFIED', 'REJECTED', 'SUSPENDED')),
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE skus (
    id                  uuid PRIMARY KEY,
    city_id             uuid        NOT NULL,
    brand_id            uuid        NOT NULL REFERENCES brands (id),
    name                text        NOT NULL,
    pack_size           text        NOT NULL,
    mrp_paise           bigint      NOT NULL CHECK (mrp_paise > 0),
    selling_price_paise bigint      NOT NULL CHECK (selling_price_paise > 0 AND selling_price_paise <= mrp_paise),
    weight_grams        integer     NOT NULL CHECK (weight_grams > 0),
    shelf_life_months   integer     NOT NULL CHECK (shelf_life_months > 0),
    barcode             text        NOT NULL UNIQUE,
    cold_chain          boolean     NOT NULL,
    status              text        NOT NULL CHECK (status IN ('ACTIVE', 'REJECTED', 'INACTIVE')),
    created_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX skus_brand_idx ON skus (brand_id, status);
