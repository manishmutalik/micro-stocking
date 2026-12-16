-- Module 0 (shared) tables: outbox, processed events, idempotency keys, audit log, settings.
-- Every table carries city_id (null = network-wide row), see docs/decisions/0009-city-id-everywhere.md.

CREATE EXTENSION IF NOT EXISTS postgis;

-- Transactional outbox: events written in the same transaction as the change that caused them.
CREATE TABLE outbox_events (
    id              uuid PRIMARY KEY,
    city_id         uuid,
    module          text        NOT NULL,
    event_type      text        NOT NULL,
    aggregate_type  text        NOT NULL,
    aggregate_id    text        NOT NULL,
    payload         jsonb       NOT NULL,
    occurred_at     timestamptz NOT NULL,
    published_at    timestamptz,
    attempts        integer     NOT NULL DEFAULT 0,
    last_error      text
);
CREATE INDEX outbox_events_unpublished_idx ON outbox_events (occurred_at) WHERE published_at IS NULL;

-- Which consumer has handled which event, so redelivery never runs a handler twice.
CREATE TABLE processed_events (
    consumer     text        NOT NULL,
    event_id     uuid        NOT NULL,
    city_id      uuid,
    processed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (consumer, event_id)
);

-- Idempotency keys for create-order, payment, carrier and webhook calls.
CREATE TABLE idempotency_keys (
    scope               text        NOT NULL,
    idempotency_key     text        NOT NULL,
    city_id             uuid,
    request_fingerprint text        NOT NULL,
    status              text        NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    result_json         jsonb,
    created_at          timestamptz NOT NULL DEFAULT now(),
    locked_until        timestamptz NOT NULL,
    completed_at        timestamptz,
    PRIMARY KEY (scope, idempotency_key)
);

-- Audit log: append-only. OPS-01, IDN-04.
CREATE TABLE audit_log (
    id          uuid PRIMARY KEY,
    city_id     uuid,
    category    text        NOT NULL CHECK (category IN ('STOCK', 'MONEY', 'SETTINGS', 'APPROVALS', 'ACCESS')),
    action      text        NOT NULL,
    entity_type text        NOT NULL,
    entity_id   text        NOT NULL,
    actor       text        NOT NULL,
    reason      text,
    before_json jsonb,
    after_json  jsonb,
    request_id  text,
    occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_log_entity_idx ON audit_log (entity_type, entity_id, occurred_at);

CREATE FUNCTION audit_log_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_log_no_update_or_delete
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_is_append_only();

-- Business settings. One global row per key (city_id null) plus optional per-city overrides.
CREATE TABLE settings (
    key        text        NOT NULL,
    city_id    uuid,
    value      text,
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by text        NOT NULL,
    CONSTRAINT settings_key_city_unique UNIQUE NULLS NOT DISTINCT (key, city_id)
);
