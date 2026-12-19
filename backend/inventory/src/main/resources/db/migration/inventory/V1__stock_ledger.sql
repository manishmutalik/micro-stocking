-- Module 3 (inventory): the stock ledger and everything that feeds it.
-- sku_id, brand_id and stockist_id refer to catalogue and identity rows by ID only: modules never join
-- across each other's tables (ADR 0001). Every table carries city_id (ADR 0009).

-- One batch of one SKU at one stockist. on_hand and reserved are maintained ONLY by the trigger on
-- stock_movements below (INV-01: on hand is always the sum of the ledger, never edited directly).
CREATE TABLE stock_batches (
    id                     uuid PRIMARY KEY,
    city_id                uuid        NOT NULL,
    brand_id               uuid        NOT NULL,
    sku_id                 uuid        NOT NULL,
    stockist_id            uuid        NOT NULL,
    batch_number           text        NOT NULL,
    expiry_date            date        NOT NULL,
    on_hand                integer     NOT NULL DEFAULT 0 CHECK (on_hand >= 0),
    reserved               integer     NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    near_expiry_flagged_at timestamptz,
    created_at             timestamptz NOT NULL DEFAULT now(),
    UNIQUE (stockist_id, sku_id, batch_number, expiry_date)
);
CREATE INDEX stock_batches_sku_idx ON stock_batches (sku_id, stockist_id);
CREATE INDEX stock_batches_brand_idx ON stock_batches (brand_id);

-- Append-only ledger. on_hand_delta changes the shelf quantity; reserved_delta changes the quantity
-- held for checkouts (INV-06: available = on hand - reserved).
CREATE TABLE stock_movements (
    id             uuid PRIMARY KEY,
    city_id        uuid        NOT NULL,
    batch_id       uuid        NOT NULL REFERENCES stock_batches (id),
    movement_type  text        NOT NULL CHECK (movement_type IN ('INBOUND', 'RESERVE', 'RELEASE', 'PICK', 'RETURN',
                                   'WRITE_OFF', 'COUNT_ADJUSTMENT', 'TRANSFER_OUT', 'TRANSFER_IN')),
    on_hand_delta  integer     NOT NULL,
    reserved_delta integer     NOT NULL DEFAULT 0,
    reason         text        NOT NULL,
    actor          text        NOT NULL,
    photo_key      text,
    reference_type text,
    reference_id   uuid,
    occurred_at    timestamptz NOT NULL DEFAULT now(),
    CHECK (on_hand_delta <> 0 OR reserved_delta <> 0)
);
CREATE INDEX stock_movements_batch_idx ON stock_movements (batch_id, occurred_at);
CREATE INDEX stock_movements_reference_idx ON stock_movements (reference_type, reference_id);

-- INV-01: the ledger can't be edited or deleted, only appended to.
CREATE FUNCTION stock_movements_are_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'stock_movements is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER stock_movements_no_update_or_delete
    BEFORE UPDATE OR DELETE ON stock_movements
    FOR EACH ROW EXECUTE FUNCTION stock_movements_are_append_only();

-- INV-01: each new movement moves the batch's totals by exactly its deltas, in the same transaction,
-- so stock_batches.on_hand always equals the sum of its movements.
CREATE FUNCTION stock_movements_apply_to_batch() RETURNS trigger AS $$
BEGIN
    UPDATE stock_batches
       SET on_hand = on_hand + NEW.on_hand_delta,
           reserved = reserved + NEW.reserved_delta
     WHERE id = NEW.batch_id;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER stock_movements_update_batch
    AFTER INSERT ON stock_movements
    FOR EACH ROW EXECUTE FUNCTION stock_movements_apply_to_batch();

-- Stock a brand (or ops) plans to send to one stockist.
CREATE TABLE inbound_notes (
    id            uuid PRIMARY KEY,
    city_id       uuid        NOT NULL,
    brand_id      uuid        NOT NULL,
    stockist_id   uuid        NOT NULL,
    status        text        NOT NULL CHECK (status IN ('EXPECTED', 'RECEIVED', 'RECEIVED_WITH_ISSUES', 'CANCELLED')),
    created_by    text        NOT NULL,
    shelf_photo_key text,
    received_by   text,
    received_at   timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX inbound_notes_stockist_idx ON inbound_notes (stockist_id, status);
CREATE INDEX inbound_notes_brand_idx ON inbound_notes (brand_id, created_at DESC);

-- One labelled carton of one SKU and batch on an inbound note. label_code is printed as a QR code.
CREATE TABLE inbound_cartons (
    id                uuid PRIMARY KEY,
    city_id           uuid        NOT NULL,
    note_id           uuid        NOT NULL REFERENCES inbound_notes (id),
    sku_id            uuid        NOT NULL,
    label_code        text        NOT NULL UNIQUE,
    position          integer     NOT NULL,
    expected_units    integer     NOT NULL CHECK (expected_units > 0),
    batch_number      text        NOT NULL,
    expiry_date       date        NOT NULL,
    status            text        NOT NULL CHECK (status IN ('EXPECTED', 'RECEIVED', 'REFUSED', 'MISSING')),
    received_units    integer CHECK (received_units >= 0),
    damaged_units     integer CHECK (damaged_units >= 0),
    received_batch    text,
    received_expiry   date,
    issue             text,
    UNIQUE (note_id, position)
);

-- Checkout holds (INV-04, INV-05). One reservation per order and stockist.
CREATE TABLE reservations (
    id          uuid PRIMARY KEY,
    city_id     uuid        NOT NULL,
    order_id    uuid        NOT NULL UNIQUE,
    stockist_id uuid        NOT NULL,
    status      text        NOT NULL CHECK (status IN ('ACTIVE', 'CONFIRMED', 'RELEASED', 'EXPIRED', 'PICKED')),
    expires_at  timestamptz NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    closed_at   timestamptz
);
CREATE INDEX reservations_expiry_idx ON reservations (expires_at) WHERE status = 'ACTIVE';

CREATE TABLE reservation_lines (
    reservation_id uuid    NOT NULL REFERENCES reservations (id),
    batch_id       uuid    NOT NULL REFERENCES stock_batches (id),
    city_id        uuid    NOT NULL,
    sku_id         uuid    NOT NULL,
    quantity       integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, batch_id)
);

-- Monthly or surprise counts (INV-08).
CREATE TABLE stock_counts (
    id             uuid PRIMARY KEY,
    city_id        uuid        NOT NULL,
    stockist_id    uuid        NOT NULL,
    kind           text        NOT NULL CHECK (kind IN ('MONTHLY', 'SURPRISE')),
    status         text        NOT NULL CHECK (status IN ('OPEN', 'SUBMITTED', 'CANCELLED')),
    started_by     text        NOT NULL,
    submitted_by   text,
    lines_total    integer,
    lines_matching integer,
    units_expected integer,
    units_counted  integer,
    units_off      integer,
    accuracy_bps   integer,
    created_at     timestamptz NOT NULL DEFAULT now(),
    submitted_at   timestamptz
);
CREATE UNIQUE INDEX stock_counts_one_open_idx ON stock_counts (stockist_id) WHERE status = 'OPEN';

CREATE TABLE stock_count_lines (
    count_id       uuid    NOT NULL REFERENCES stock_counts (id),
    batch_id       uuid    NOT NULL REFERENCES stock_batches (id),
    city_id        uuid    NOT NULL,
    position       integer NOT NULL,
    expected_units integer,
    counted_units  integer CHECK (counted_units >= 0),
    PRIMARY KEY (count_id, batch_id)
);

-- A brand's request to have stock sent back; ops carry it out as a transfer to the brand.
CREATE TABLE return_requests (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    brand_id     uuid        NOT NULL,
    sku_id       uuid        NOT NULL,
    stockist_id  uuid,
    batch_id     uuid REFERENCES stock_batches (id),
    units        integer     NOT NULL CHECK (units > 0),
    reason       text        NOT NULL,
    status       text        NOT NULL CHECK (status IN ('REQUESTED', 'DONE', 'CANCELLED')),
    requested_by text        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    closed_at    timestamptz
);
CREATE INDEX return_requests_brand_idx ON return_requests (brand_id, status);

-- Last LowStock alert per SKU and area, so the alert fires once when stock drops, not on every sale.
CREATE TABLE low_stock_alerts (
    sku_id     uuid        NOT NULL,
    area_id    uuid        NOT NULL,
    city_id    uuid        NOT NULL,
    raised_at  timestamptz NOT NULL DEFAULT now(),
    cleared_at timestamptz,
    PRIMARY KEY (sku_id, area_id)
);
