-- Module 7 (payments), build step 4: customer payments and refunds. order_id and brand_id refer to
-- other modules' rows by ID only (ADR 0001). Money is integer paise (PAY-01). city_id on every table (ADR 0009).

CREATE TABLE payments (
    id          uuid PRIMARY KEY,
    city_id     uuid        NOT NULL,
    order_id    uuid        NOT NULL UNIQUE,
    brand_id    uuid        NOT NULL,
    amount_paise bigint     NOT NULL CHECK (amount_paise > 0),
    gateway     text        NOT NULL,
    gateway_ref text        NOT NULL,
    -- TODO(decision: payment collector): NETWORK (the network's gateway account) or BRAND (each brand's own).
    collector   text        NOT NULL CHECK (collector IN ('NETWORK', 'BRAND')),
    status      text        NOT NULL CHECK (status IN ('CREATED', 'CAPTURED', 'FAILED', 'CANCELLED')),
    method      text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    captured_at timestamptz,
    UNIQUE (gateway, gateway_ref)
);

CREATE TABLE refunds (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    payment_id   uuid        NOT NULL REFERENCES payments (id),
    amount_paise bigint      NOT NULL CHECK (amount_paise > 0),
    reason       text        NOT NULL,
    gateway_ref  text        NOT NULL,
    status       text        NOT NULL CHECK (status IN ('PENDING', 'PROCESSED', 'FAILED')),
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX refunds_payment_idx ON refunds (payment_id);
