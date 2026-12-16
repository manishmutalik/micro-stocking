-- Module 1 (identity), build step 2: users, roles, OTP challenges, sessions, brand users, staff
-- users and stockist verification documents. Every table carries city_id (null = network-wide).
-- brand_id and area_id refer to other modules by ID only: no foreign keys across modules.

-- People who sign in with a phone OTP: customers, stockists and brand users.
CREATE TABLE users (
    id           uuid PRIMARY KEY,
    city_id      uuid,
    phone        text        NOT NULL UNIQUE,
    display_name text,
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- The five roles and what each may do, returned by GET /me.
CREATE TABLE roles (
    code        text PRIMARY KEY CHECK (code IN ('customer', 'stockist', 'brand_user', 'ops', 'admin')),
    city_id     uuid,
    description text   NOT NULL,
    permissions text[] NOT NULL
);

INSERT INTO roles (code, description, permissions) VALUES
    ('customer',   'Buys from a brand''s Storefront', ARRAY['orders:own:read', 'orders:own:self-service']),
    ('stockist',   'Verified home stockist (after IDN-02 approval)',
                   ARRAY['stockist:own:read', 'stockist:own:apply', 'stock:assigned:read', 'orders:assigned:read']),
    ('brand_user', 'Member of one brand''s team',
                   ARRAY['brand:own:read', 'brand:own:write', 'skus:own:write', 'brand-users:own:invite']),
    ('ops',        'Network operations team',
                   ARRAY['approvals:read', 'approvals:decide', 'documents:view', 'settings:read']),
    ('admin',      'Operations admin: everything ops can do, plus settings, payouts and large write-offs (OPS-02)',
                   ARRAY['approvals:read', 'approvals:decide', 'documents:view', 'settings:read', 'settings:write']);

-- One-time passwords for phone sign-in (IDN-01). Only a hash of the code is stored.
CREATE TABLE otp_challenges (
    id          uuid PRIMARY KEY,
    city_id     uuid,
    phone       text        NOT NULL,
    purpose     text        NOT NULL CHECK (purpose IN ('CUSTOMER', 'STOCKIST', 'BRAND')),
    code_hash   text        NOT NULL,
    expires_at  timestamptz NOT NULL,
    attempts    integer     NOT NULL DEFAULT 0,
    verified_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX otp_challenges_phone_idx ON otp_challenges (phone, created_at);

-- Every token the backend issues, for audit and (later) revocation. Tokens themselves are stateless.
CREATE TABLE sessions (
    id         uuid PRIMARY KEY,
    city_id    uuid,
    subject_id uuid        NOT NULL, -- users.id or staff_users.id
    kind       text        NOT NULL CHECK (kind IN ('OTP', 'STAFF_SSO', 'REFRESH')),
    roles      text[]      NOT NULL,
    brand_id   uuid,
    stockist_id uuid,
    issued_at  timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX sessions_subject_idx ON sessions (subject_id, issued_at);

-- Staff who run the ops console. IDN-05: they sign in only through single sign-on, so there is
-- deliberately no password column. A staff member must be listed here (and active) to sign in.
CREATE TABLE staff_users (
    id              uuid PRIMARY KEY,
    city_id         uuid,
    email           text        NOT NULL UNIQUE,
    display_name    text        NOT NULL,
    roles           text[]      NOT NULL CHECK (roles <@ ARRAY['ops', 'admin']::text[] AND cardinality(roles) > 0),
    sso_provider    text CHECK (sso_provider IN ('GOOGLE', 'MICROSOFT', 'DEV')),
    sso_subject     text,
    active          boolean     NOT NULL DEFAULT true,
    created_at      timestamptz NOT NULL DEFAULT now(),
    last_sign_in_at timestamptz
);

-- Members of a brand's team. A phone belongs to at most one brand (see ADR 0013).
CREATE TABLE brand_users (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    brand_id     uuid        NOT NULL,
    user_id      uuid REFERENCES users (id),
    phone        text        NOT NULL,
    display_name text        NOT NULL,
    email        text,
    brand_role   text        NOT NULL CHECK (brand_role IN ('ADMIN', 'MEMBER')),
    status       text        NOT NULL CHECK (status IN ('INVITED', 'ACTIVE', 'REMOVED')),
    invited_by   text        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX brand_users_one_brand_per_phone ON brand_users (phone) WHERE status <> 'REMOVED';
CREATE INDEX brand_users_brand_idx ON brand_users (brand_id);

-- Stockist applications live in stockist_profiles (status APPLIED until approved, IDN-02).
ALTER TABLE stockist_profiles
    ADD COLUMN user_id            uuid UNIQUE REFERENCES users (id),
    ADD COLUMN storage_point      text,
    ADD COLUMN preferred_language text NOT NULL DEFAULT 'en' CHECK (preferred_language IN ('en', 'hi', 'mr')),
    ADD COLUMN status_reason      text,
    ADD COLUMN applied_at         timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN approved_at        timestamptz;

-- The five verification checks of IDN-02, one row per check, each with its document.
-- IDN-04: the document is stored only encrypted (AES-256-GCM); every view is audited.
CREATE TABLE stockist_documents (
    id            uuid PRIMARY KEY,
    city_id       uuid        NOT NULL,
    stockist_id   uuid        NOT NULL REFERENCES stockist_profiles (id),
    check_type    text        NOT NULL CHECK (check_type IN
                      ('ID_PROOF', 'ADDRESS_PROOF', 'POLICE_VERIFICATION', 'SOCIETY_NOC', 'FSSAI_REGISTRATION')),
    file_name     text        NOT NULL,
    content_type  text        NOT NULL,
    size_bytes    integer     NOT NULL,
    ciphertext    bytea       NOT NULL,
    iv            bytea       NOT NULL,
    key_version   text        NOT NULL,
    status        text        NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    review_note   text,
    reviewed_by   text,
    reviewed_at   timestamptz,
    uploaded_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (stockist_id, check_type)
);
