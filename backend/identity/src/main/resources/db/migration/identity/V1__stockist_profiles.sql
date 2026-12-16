-- Module 1 (identity): stockist profiles. Step 1 creates only this table so the local seed has
-- stockists; users, OTP challenges, documents and verification checks follow in build step 2.
-- area_id refers to dispatch.areas by ID only: modules never join across each other's tables.

CREATE TABLE stockist_profiles (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    area_id      uuid        NOT NULL,
    display_name text        NOT NULL,
    phone        text        NOT NULL UNIQUE,
    address      text        NOT NULL,
    location     geography(Point, 4326) NOT NULL,
    status       text        NOT NULL CHECK (status IN ('APPLIED', 'APPROVED', 'SUSPENDED', 'REJECTED')),
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX stockist_profiles_area_idx ON stockist_profiles (area_id, status);
