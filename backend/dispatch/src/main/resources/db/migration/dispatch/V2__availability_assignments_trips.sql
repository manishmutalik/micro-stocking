-- Module 5 (dispatch), build step 5: stockist availability, delivery slots, assignments (order part →
-- stockist, with the DSP-01 score breakdown), trips and their drops, and brand commitments per area.

-- Stockist app `availability` (design K5). A stockist without a row packs every day with the default
-- capacity `dispatch.defaultMaxOrdersPerSlot`.
CREATE TABLE stockist_availability (
    stockist_id         uuid PRIMARY KEY,
    city_id             uuid        NOT NULL,
    days                text        NOT NULL,          -- e.g. 'MONDAY,TUESDAY'
    pack_from           time        NOT NULL,
    pack_until          time        NOT NULL,
    max_orders_per_slot integer     NOT NULL CHECK (max_orders_per_slot >= 0),
    leave_from          date,
    leave_until         date,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    updated_by          text        NOT NULL,
    CHECK (pack_from < pack_until)
);

-- One delivery slot of a city: the same-day window of a date, or an express window.
-- plan_at = window start - dispatch.planLeadMinutes (DSP-04); it is also the pack deadline.
CREATE TABLE delivery_slots (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL REFERENCES cities (id),
    slot_date    date        NOT NULL,
    window_start time        NOT NULL,
    window_end   time        NOT NULL,
    kind         text        NOT NULL CHECK (kind IN ('SAME_DAY', 'EXPRESS')),
    starts_at    timestamptz NOT NULL,
    plan_at      timestamptz NOT NULL,
    planned_at   timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (city_id, slot_date, window_start, window_end, kind)
);
CREATE INDEX delivery_slots_plan_idx ON delivery_slots (plan_at) WHERE planned_at IS NULL;

-- Which stockist packs which part of an order (DSP-01, DSP-02). A reassignment (DSP-03, ops override)
-- closes the row as REASSIGNED and adds a new one, so every choice and its score stay on record.
CREATE TABLE assignments (
    id              uuid PRIMARY KEY,
    city_id         uuid        NOT NULL,
    order_id        uuid        NOT NULL,
    part            smallint    NOT NULL CHECK (part >= 1),
    stockist_id     uuid        NOT NULL,
    slot_id         uuid        NOT NULL REFERENCES delivery_slots (id),
    area_id         uuid        NOT NULL,
    brand_id        uuid        NOT NULL,
    brand_name      text        NOT NULL,
    channel         text        NOT NULL CHECK (channel IN ('STOREFRONT', 'FULFIL')),
    order_code      text        NOT NULL,
    order_value_paise bigint    NOT NULL CHECK (order_value_paise >= 0),
    drop_key        text        NOT NULL,          -- DSP-05: same key + same slot = one drop
    drop_label      text        NOT NULL,          -- building and area, shown on trip plans (no phone, no flat)
    drop_latitude   double precision NOT NULL,
    drop_longitude  double precision NOT NULL,
    instructions    text,                          -- packing instructions for the stockist
    status          text        NOT NULL CHECK (status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED', 'REASSIGNED', 'CANCELLED', 'FAILED')),
    pack_deadline   timestamptz NOT NULL,
    score_total     double precision,
    score_breakdown jsonb       NOT NULL DEFAULT '{}'::jsonb,
    assigned_by     text        NOT NULL,          -- system:dispatch or the ops user (override)
    reason          text,                          -- why it was chosen, moved or failed
    pack_photo_key  text,
    packed_at       timestamptz,
    deadline_missed boolean     NOT NULL DEFAULT false,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX assignments_live_part_idx ON assignments (order_id, part)
    WHERE status IN ('PROVISIONAL', 'ASSIGNED', 'PACKED', 'FAILED');
CREATE INDEX assignments_stockist_slot_idx ON assignments (stockist_id, slot_id);
CREATE INDEX assignments_area_month_idx ON assignments (area_id, created_at);
CREATE INDEX assignments_deadline_idx ON assignments (pack_deadline) WHERE status = 'ASSIGNED';

CREATE TABLE assignment_lines (
    assignment_id uuid    NOT NULL REFERENCES assignments (id),
    city_id       uuid    NOT NULL,
    sku_id        uuid    NOT NULL,
    name          text    NOT NULL,
    pack_size     text    NOT NULL,
    quantity      integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (assignment_id, sku_id)
);

-- One carrier booking: one pickup at one stockist, one or more drops (DSP-04).
CREATE TABLE trips (
    id                 uuid PRIMARY KEY,
    city_id            uuid        NOT NULL,
    slot_id            uuid        NOT NULL REFERENCES delivery_slots (id),
    stockist_id        uuid        NOT NULL,
    drop_area_id       uuid        NOT NULL,
    carrier_code       text,                      -- DSP-06: chosen at planning; delivery may change it (DLV-01)
    status             text        NOT NULL CHECK (status IN ('PLANNED', 'BOOKED', 'PICKED_UP', 'DELIVERED', 'FAILED', 'CANCELLED')),
    trip_code          text        NOT NULL UNIQUE, -- shown as the QR the rider scans (design K4)
    quote_paise        bigint,
    price_paise        bigint,
    planned_at         timestamptz NOT NULL DEFAULT now(),
    booked_at          timestamptz,
    picked_up_at       timestamptz,
    updated_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX trips_slot_idx ON trips (slot_id);
CREATE INDEX trips_city_carrier_idx ON trips (city_id, planned_at) WHERE status <> 'CANCELLED';

-- DSP-05: one drop per address in a trip, holding every order part for that address.
CREATE TABLE trip_drops (
    id          uuid PRIMARY KEY,
    trip_id     uuid             NOT NULL REFERENCES trips (id),
    city_id     uuid             NOT NULL,
    sequence    smallint         NOT NULL,
    drop_key    text             NOT NULL,
    label       text             NOT NULL,
    latitude    double precision NOT NULL,
    longitude   double precision NOT NULL,
    status      text             NOT NULL CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED')) DEFAULT 'PENDING'
);
CREATE INDEX trip_drops_trip_idx ON trip_drops (trip_id);

CREATE TABLE trip_drop_parts (
    drop_id       uuid NOT NULL REFERENCES trip_drops (id),
    assignment_id uuid NOT NULL REFERENCES assignments (id),
    city_id       uuid NOT NULL,
    order_id      uuid NOT NULL,
    PRIMARY KEY (drop_id, assignment_id)
);
CREATE INDEX trip_drop_parts_order_idx ON trip_drop_parts (order_id);

-- DSP-07: brands committed to an area, with the orders a month they promised.
CREATE TABLE area_brand_commitments (
    id               uuid PRIMARY KEY,
    city_id          uuid        NOT NULL,
    area_id          uuid        NOT NULL REFERENCES areas (id),
    brand_id         uuid        NOT NULL,
    orders_per_month integer     NOT NULL CHECK (orders_per_month > 0),
    recorded_by      text        NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (area_id, brand_id)
);
