-- Module 6 (delivery), build step 5: carriers enabled per city, bookings (one per trip), raw carrier
-- webhooks (DLV-03), proof of delivery (DLV-02) and failed deliveries (DLV-04).

-- Carriers per city. mode MANUAL: booked by hand in the carrier's app and recorded here (DLV-05);
-- API: booked through the adapter. The test carrier `fake` stands in for a real API in local and demo.
CREATE TABLE carriers (
    city_id             uuid    NOT NULL,
    code                text    NOT NULL,
    name                text    NOT NULL,
    mode                text    NOT NULL CHECK (mode IN ('MANUAL', 'API')),
    supports_multi_drop boolean NOT NULL,
    enabled             boolean NOT NULL DEFAULT true,
    PRIMARY KEY (city_id, code)
);

-- One live booking per trip; a failed or cancelled one stays for the record (DLV-01 retries add rows).
CREATE TABLE carrier_bookings (
    id                 uuid PRIMARY KEY,
    city_id            uuid        NOT NULL,
    trip_id            uuid        NOT NULL,
    carrier_code       text        NOT NULL,
    external_id        text,                       -- the carrier's booking ID (typed in by ops for manual bookings)
    quoted_paise       bigint,
    final_paise        bigint,
    status             text        NOT NULL CHECK (status IN ('BOOKED', 'PICKED_UP', 'OUT_FOR_DELIVERY', 'DELIVERED',
                                       'PARTLY_FAILED', 'FAILED', 'CANCELLED', 'BOOKING_FAILED')),
    idempotency_key    text        NOT NULL,
    booked_by          text        NOT NULL,       -- system:delivery or the ops user (manual, DLV-05)
    failure_reason     text,
    handover_photo_key text,                       -- stockist's photo when the rider took the packs (design K4)
    picked_up_at       timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX carrier_bookings_live_trip_idx ON carrier_bookings (trip_id)
    WHERE status NOT IN ('CANCELLED', 'BOOKING_FAILED');
CREATE UNIQUE INDEX carrier_bookings_external_idx ON carrier_bookings (carrier_code, external_id) WHERE external_id IS NOT NULL;

-- DLV-03: every webhook stored raw, de-duplicated by the carrier's event ID.
CREATE TABLE carrier_events (
    id                uuid PRIMARY KEY,
    city_id           uuid        NOT NULL,
    carrier_code      text        NOT NULL,
    external_event_id text        NOT NULL,
    booking_id        uuid REFERENCES carrier_bookings (id),
    payload           text        NOT NULL,
    headers           jsonb       NOT NULL,
    outcome           text        NOT NULL,       -- APPLIED, IGNORED, REJECTED_NO_PROOF, UNKNOWN_BOOKING
    received_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (carrier_code, external_event_id)
);

-- DLV-02: the rider's photo, and the customer's OTP for orders above delivery.otpRequiredAbove.
CREATE TABLE proof_of_delivery (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    booking_id   uuid        NOT NULL REFERENCES carrier_bookings (id),
    order_id     uuid        NOT NULL,
    photo_url    text        NOT NULL,
    otp_verified boolean     NOT NULL,
    delivered_at timestamptz NOT NULL,
    UNIQUE (booking_id, order_id)
);

-- DLV-04: why a delivery failed, what it cost and who pays.
CREATE TABLE failed_deliveries (
    id          uuid PRIMARY KEY,
    city_id     uuid        NOT NULL,
    booking_id  uuid        NOT NULL REFERENCES carrier_bookings (id),
    trip_id     uuid        NOT NULL,
    order_id    uuid        NOT NULL,
    cause       text        NOT NULL CHECK (cause IN ('CUSTOMER_UNAVAILABLE', 'WRONG_ADDRESS', 'REFUSED', 'CARRIER_DAMAGE',
                                'CARRIER_LOSS', 'PACKING_ERROR', 'UNKNOWN')),
    payer       text        NOT NULL CHECK (payer IN ('CUSTOMER', 'BRAND_POLICY', 'CARRIER', 'NETWORK', 'TO_BE_DECIDED')),
    cost_paise  bigint      NOT NULL CHECK (cost_paise >= 0),
    carrier_note text,
    status      text        NOT NULL CHECK (status IN ('OPEN', 'RESOLVED')),
    resolution  text,
    resolved_by text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz,
    UNIQUE (booking_id, order_id)
);
