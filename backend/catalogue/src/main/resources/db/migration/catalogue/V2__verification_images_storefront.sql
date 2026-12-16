-- Module 2 (catalogue), build step 2: brand verification details and documents, SKU images,
-- Storefront page settings and brand themes. Money columns are integer paise (PAY-01).

-- Brand sign-up details. The bank account number is stored only encrypted; the last four digits
-- are kept in clear for display. Together they are the brand's "bank details reference" until the
-- payments module takes over payout accounts (build step 8).
ALTER TABLE brands
    ADD COLUMN contact_name             text,
    ADD COLUMN contact_email            text,
    ADD COLUMN bank_account_name        text,
    ADD COLUMN bank_ifsc                text,
    ADD COLUMN bank_account_last4       text,
    ADD COLUMN bank_account_ciphertext  bytea,
    ADD COLUMN bank_account_iv          bytea,
    ADD COLUMN bank_account_key_version text,
    ADD COLUMN status_reason            text,
    ADD COLUMN submitted_at             timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN verified_at              timestamptz,
    -- CAT-05: a plan change waits here until the first day of the next billing month.
    ADD COLUMN pending_plan             text CHECK (pending_plan IN ('FULFIL', 'STOREFRONT')),
    ADD COLUMN pending_plan_from        date,
    ADD CONSTRAINT brands_pending_plan_has_date CHECK ((pending_plan IS NULL) = (pending_plan_from IS NULL));

-- The three verification checks of CAT-02 (GST, FSSAI licence, bank account), one row each.
-- Documents are encrypted like stockist documents (IDN-04 applied to brands too); views are audited.
CREATE TABLE brand_documents (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    brand_id     uuid        NOT NULL REFERENCES brands (id),
    check_type   text        NOT NULL CHECK (check_type IN ('GST_REGISTRATION', 'FSSAI_LICENCE', 'BANK_ACCOUNT')),
    file_name    text        NOT NULL,
    content_type text        NOT NULL,
    size_bytes   integer     NOT NULL,
    ciphertext   bytea       NOT NULL,
    iv           bytea       NOT NULL,
    key_version  text        NOT NULL,
    status       text        NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    review_note  text,
    reviewed_by  text,
    reviewed_at  timestamptz,
    uploaded_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (brand_id, check_type)
);

ALTER TABLE skus
    ADD COLUMN updated_at     timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN deactivated_at timestamptz;

-- Product photos. storage_key points into object storage (S3 in AWS, a local folder in development).
CREATE TABLE sku_images (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    sku_id       uuid        NOT NULL REFERENCES skus (id),
    storage_key  text        NOT NULL UNIQUE,
    content_type text        NOT NULL,
    position     integer     NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX sku_images_sku_idx ON sku_images (sku_id, position);

-- Storefront page settings, one row per brand. The store address is brands.slug.
-- CAT-04: delivery-fee policy is pass to customer, absorb, or absorb above an order value.
CREATE TABLE storefront_settings (
    brand_id            uuid PRIMARY KEY REFERENCES brands (id),
    city_id             uuid        NOT NULL,
    logo_key            text,
    banner_key          text,
    story               text,
    delivery_fee_policy text        NOT NULL DEFAULT 'PASS_TO_CUSTOMER'
        CHECK (delivery_fee_policy IN ('PASS_TO_CUSTOMER', 'ABSORB', 'ABSORB_ABOVE')),
    absorb_above_paise  bigint CHECK (absorb_above_paise > 0),
    packing_label_note  text,
    theme_version       integer,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT storefront_threshold_only_for_absorb_above
        CHECK ((delivery_fee_policy = 'ABSORB_ABOVE') = (absorb_above_paise IS NOT NULL))
);

-- CAT-06: each saved theme is a new version, stored as design tokens (CSS variables).
CREATE TABLE brand_themes (
    id                   uuid PRIMARY KEY,
    city_id              uuid        NOT NULL,
    brand_id             uuid        NOT NULL REFERENCES brands (id),
    version              integer     NOT NULL,
    primary_hex          text        NOT NULL,
    accent_hex           text,
    font                 text        NOT NULL,
    tokens               jsonb       NOT NULL,
    fell_back_to_default boolean     NOT NULL,
    notes                text[]      NOT NULL,
    created_at           timestamptz NOT NULL DEFAULT now(),
    UNIQUE (brand_id, version)
);
