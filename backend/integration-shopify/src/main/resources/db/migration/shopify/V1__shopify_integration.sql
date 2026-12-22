-- Module 9 (Shopify integration), build step 7. Owns the handover's shopify_shops, shopify_sku_map,
-- shopify_order_links and shopify_sync_log, plus the tables the flows need: link codes, the shop's variants,
-- city locations, received webhooks (SHP-01) and the outgoing sync queue. IDs of other modules' rows (brands,
-- SKUs, orders, cities) are kept without foreign keys (ADR 0001).

-- One row per Shopify store that installed the app. The offline access token is encrypted with the
-- documents key (ADR 0014). A shop is PENDING_LINK until a brand's connection code ties it to a verified
-- Fulfil brand; SHP-05: uninstalling makes it INACTIVE and stops every sync at once.
CREATE TABLE shopify_shops (
    id                  uuid PRIMARY KEY,
    city_id             uuid,                       -- the linked brand's city; null until linked
    shop_domain         text        NOT NULL UNIQUE, -- e.g. little-ghee-farm.myshopify.com
    brand_id            uuid,
    status              text        NOT NULL CHECK (status IN ('PENDING_LINK', 'ACTIVE', 'INACTIVE')),
    token_ciphertext    bytea,
    token_iv            bytea,
    token_key_version   text,
    scopes              text        NOT NULL DEFAULT '',
    shop_name           text,
    -- Delivery options offered at the shop's checkout (flow 6). A null rate means "the network's fee".
    offer_same_day      boolean     NOT NULL DEFAULT true,
    offer_express       boolean     NOT NULL DEFAULT true,
    same_day_rate_paise bigint CHECK (same_day_rate_paise >= 0),
    express_rate_paise  bigint CHECK (express_rate_paise >= 0),
    carrier_service_id  text,
    installed_at        timestamptz NOT NULL DEFAULT now(),
    linked_at           timestamptz,
    uninstalled_at      timestamptz,
    updated_at          timestamptz NOT NULL DEFAULT now()
);
-- One active shop per brand.
CREATE UNIQUE INDEX shopify_shops_active_brand ON shopify_shops (brand_id) WHERE status = 'ACTIVE';

-- Short codes a brand user makes in the brand portal and pastes in the app inside Shopify (or carries in
-- the install link) to prove the store is theirs. Valid for `shopify.linkCodeValidMinutes`, used once.
CREATE TABLE shopify_link_codes (
    code       text PRIMARY KEY,
    city_id    uuid        NOT NULL,
    brand_id   uuid        NOT NULL,
    created_by text        NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    shop_id    uuid REFERENCES shopify_shops (id),
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Flow 4: the Shopify location that holds the network's stock for each city the brand sells in.
CREATE TABLE shopify_locations (
    shop_id       uuid        NOT NULL REFERENCES shopify_shops (id),
    city_id       uuid        NOT NULL,
    location_gid  text        NOT NULL,
    location_name text        NOT NULL,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (shop_id, city_id)
);

-- The shop's product variants as last read from Shopify, for mapping (flow 2) and stock pushes.
CREATE TABLE shopify_variants (
    shop_id            uuid        NOT NULL REFERENCES shopify_shops (id),
    variant_gid        text        NOT NULL,
    city_id            uuid,
    product_title      text        NOT NULL,
    variant_title      text,
    sku                text,
    barcode            text,
    inventory_item_gid text,
    price_paise        bigint,
    synced_at          timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (shop_id, variant_gid)
);

-- Flow 2: each variant matched to one of the brand's verified SKUs. Unmatched variants have no row and are
-- ignored (orders containing them are left to the brand).
CREATE TABLE shopify_sku_map (
    shop_id     uuid        NOT NULL REFERENCES shopify_shops (id),
    variant_gid text        NOT NULL,
    city_id     uuid,
    sku_id      uuid        NOT NULL,
    matched_by  text        NOT NULL CHECK (matched_by IN ('BARCODE', 'SKU_CODE', 'BRAND')),
    mapped_at   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (shop_id, variant_gid)
);

-- Flow 3: what happened to each Shopify order. IMPORTED orders point at the network order; LEFT_TO_BRAND
-- records why the brand ships it themselves (SHP-03: never half-imported).
CREATE TABLE shopify_order_links (
    id                 uuid PRIMARY KEY,
    city_id            uuid,
    shop_id            uuid        NOT NULL REFERENCES shopify_shops (id),
    shopify_order_id   text        NOT NULL,
    shopify_order_name text        NOT NULL,
    order_id           uuid UNIQUE,
    status             text        NOT NULL CHECK (status IN ('IMPORTED', 'LEFT_TO_BRAND')),
    reason_code        text,
    reason             text,
    fulfillment_gid    text,
    tracking_state     text        NOT NULL DEFAULT 'NONE'
                                   CHECK (tracking_state IN ('NONE', 'FULFILLED', 'DELIVERED', 'FAILED')),
    cancelled_on_shop  boolean     NOT NULL DEFAULT false,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    UNIQUE (shop_id, shopify_order_id)
);

-- SHP-01: every webhook is processed once, by Shopify's webhook ID.
CREATE TABLE shopify_webhooks (
    webhook_id  text PRIMARY KEY,
    city_id     uuid,
    shop_domain text        NOT NULL,
    topic       text        NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now()
);

-- Writes to Shopify (stock and tracking) wait here and are retried, so a Shopify outage never holds back
-- packing or delivery. A queued stock push per shop and city absorbs every change until it is due (flow 4).
CREATE TABLE shopify_tasks (
    id         uuid PRIMARY KEY,
    city_id    uuid,
    shop_id    uuid        NOT NULL REFERENCES shopify_shops (id),
    kind       text        NOT NULL CHECK (kind IN ('PUSH_STOCK', 'FULFIL', 'MARK_DELIVERED', 'MARK_FAILED', 'SETUP_CARRIER')),
    dedupe_key text        NOT NULL,
    payload    jsonb       NOT NULL DEFAULT '{}'::jsonb,
    status     text        NOT NULL CHECK (status IN ('QUEUED', 'DONE', 'FAILED', 'DROPPED')),
    attempts   integer     NOT NULL DEFAULT 0,
    due_at     timestamptz NOT NULL,
    last_error text,
    created_at timestamptz NOT NULL DEFAULT now(),
    done_at    timestamptz
);
CREATE UNIQUE INDEX shopify_tasks_queued_unique ON shopify_tasks (dedupe_key) WHERE status = 'QUEUED';
CREATE INDEX shopify_tasks_due_idx ON shopify_tasks (due_at) WHERE status = 'QUEUED';

-- What the brand and ops see as the connection's history and sync errors (brand portal `shopify`).
CREATE TABLE shopify_sync_log (
    id        uuid PRIMARY KEY,
    city_id   uuid,
    shop_id   uuid        NOT NULL REFERENCES shopify_shops (id),
    kind      text        NOT NULL CHECK (kind IN ('INSTALL', 'LINK', 'PRODUCTS', 'ORDER_IN', 'STOCK_OUT', 'TRACKING_OUT',
                              'UNINSTALL', 'PRIVACY', 'SETTINGS')),
    ok        boolean     NOT NULL,
    message   text        NOT NULL,
    reference text,
    at        timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX shopify_sync_log_shop_idx ON shopify_sync_log (shop_id, at DESC);
