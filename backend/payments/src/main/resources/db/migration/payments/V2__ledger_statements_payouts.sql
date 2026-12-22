-- Module 7 (payments), build step 8: the double-entry money ledger, brand plan subscriptions, weekly
-- statements and fee invoices, stockist monthly earnings, and payouts. IDs of other modules' rows are kept
-- without foreign keys (ADR 0001). Money is integer paise (PAY-01). city_id on every table (ADR 0009).

-- Who bears a refund: BRAND (it reduces the brand's sale) or NETWORK (the network's cost, e.g. a late delivery).
ALTER TABLE refunds ADD COLUMN charged_to text NOT NULL DEFAULT 'BRAND' CHECK (charged_to IN ('BRAND', 'NETWORK'));
ALTER TABLE refunds ALTER COLUMN charged_to DROP DEFAULT;
UPDATE refunds SET charged_to = 'NETWORK' WHERE reason ILIKE '%delivery fee refunded%';

-- PAY-01: one row per movement of money, with two or more balanced entries. accounting_date is the city
-- date the movement belongs to; brand statements are cut on it.
CREATE TABLE ledger_transactions (
    id              uuid PRIMARY KEY,
    city_id         uuid        NOT NULL,
    kind            text        NOT NULL,
    reference_id    uuid        NOT NULL,   -- the payment, refund, order, statement ... it records
    brand_id        uuid,
    stockist_id     uuid,
    order_id        uuid,
    accounting_date date        NOT NULL,
    note            text        NOT NULL,
    reverses_id     uuid UNIQUE REFERENCES ledger_transactions (id),
    created_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (kind, reference_id)             -- the same money is never booked twice
);
CREATE INDEX ledger_transactions_brand_idx ON ledger_transactions (brand_id, accounting_date);
CREATE INDEX ledger_transactions_order_idx ON ledger_transactions (order_id);

CREATE TABLE ledger_entries (
    id             uuid PRIMARY KEY,
    city_id        uuid   NOT NULL,
    transaction_id uuid   NOT NULL REFERENCES ledger_transactions (id),
    account        text   NOT NULL,
    line           text,                    -- the statement or earnings line it shows as
    debit_paise    bigint NOT NULL DEFAULT 0 CHECK (debit_paise >= 0),
    credit_paise   bigint NOT NULL DEFAULT 0 CHECK (credit_paise >= 0),
    CHECK ((debit_paise > 0) <> (credit_paise > 0))
);
CREATE INDEX ledger_entries_transaction_idx ON ledger_entries (transaction_id);
CREATE INDEX ledger_entries_account_idx ON ledger_entries (account);

-- PAY-01: ledger rows are never edited or deleted, only reversed by a new transaction.
CREATE FUNCTION money_ledger_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER ledger_transactions_no_change BEFORE UPDATE OR DELETE ON ledger_transactions
    FOR EACH ROW EXECUTE FUNCTION money_ledger_is_append_only();
CREATE TRIGGER ledger_entries_no_change BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION money_ledger_is_append_only();

-- PAY-01: debits equal credits in every transaction, checked when the database transaction commits.
CREATE FUNCTION money_ledger_must_balance() RETURNS trigger AS $$
DECLARE
    difference bigint;
BEGIN
    SELECT sum(debit_paise) - sum(credit_paise) INTO difference
    FROM ledger_entries WHERE transaction_id = NEW.transaction_id;
    IF difference <> 0 THEN
        RAISE EXCEPTION 'ledger transaction % does not balance (off by % paise)', NEW.transaction_id, difference;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
CREATE CONSTRAINT TRIGGER ledger_entries_balance AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION money_ledger_must_balance();

-- Payments and refunds from before the ledger existed. Orders already delivered are booked by the first
-- statement run, which picks up any delivered order the ledger is missing.
WITH paid AS (
    INSERT INTO ledger_transactions (id, city_id, kind, reference_id, brand_id, order_id, accounting_date, note)
    SELECT gen_random_uuid(), city_id, 'PAYMENT_CAPTURED', id, brand_id, order_id,
           (coalesce(captured_at, created_at) AT TIME ZONE 'Asia/Kolkata')::date, 'Customer payment (before step 8)'
    FROM payments WHERE status = 'CAPTURED' AND collector = 'NETWORK'
    RETURNING id, city_id, reference_id
)
INSERT INTO ledger_entries (id, city_id, transaction_id, account, debit_paise, credit_paise)
SELECT gen_random_uuid(), paid.city_id, paid.id, side.account, side.debit * p.amount_paise, side.credit * p.amount_paise
FROM paid JOIN payments p ON p.id = paid.reference_id
CROSS JOIN (VALUES ('GATEWAY', 1, 0), ('CUSTOMER_DEPOSITS', 0, 1)) AS side (account, debit, credit);

WITH refunded AS (
    INSERT INTO ledger_transactions (id, city_id, kind, reference_id, brand_id, order_id, accounting_date, note)
    SELECT gen_random_uuid(), r.city_id, 'REFUND', r.id, p.brand_id, p.order_id,
           (r.created_at AT TIME ZONE 'Asia/Kolkata')::date, r.reason
    FROM refunds r JOIN payments p ON p.id = r.payment_id
    WHERE r.status <> 'FAILED' AND p.status = 'CAPTURED' AND p.collector = 'NETWORK'
    RETURNING id, city_id, reference_id
)
INSERT INTO ledger_entries (id, city_id, transaction_id, account, debit_paise, credit_paise)
SELECT gen_random_uuid(), refunded.city_id, refunded.id,
       CASE WHEN side.debit = 0 THEN 'GATEWAY' WHEN r.charged_to = 'NETWORK' THEN 'REFUND_COST' ELSE 'CUSTOMER_DEPOSITS' END,
       side.debit * r.amount_paise, side.credit * r.amount_paise
FROM refunded JOIN refunds r ON r.id = refunded.reference_id
CROSS JOIN (VALUES (1, 0), (0, 1)) AS side (debit, credit);

-- One row per brand: how far its statements have been cut. Locked by everything that books money for the
-- brand, so nothing lands in a week that is already closed.
CREATE TABLE brand_accounts (
    brand_id       uuid PRIMARY KEY,
    city_id        uuid NOT NULL,
    billed_through date NOT NULL            -- a Sunday; the day before the first week at first
);

-- PAY-03 / CAT-05: which plan a brand is on from which day.
CREATE TABLE plan_subscriptions (
    brand_id       uuid NOT NULL,
    city_id        uuid NOT NULL,
    plan           text NOT NULL CHECK (plan IN ('FULFIL', 'STOREFRONT')),
    starts_on      date NOT NULL,
    first_paid_day date NOT NULL,           -- PAY-03: a Storefront brand's first month is free
    PRIMARY KEY (brand_id, starts_on)
);

-- PAY-04: one per brand and week with activity. Every amount can be recomputed from the ledger.
CREATE TABLE brand_statements (
    id            uuid PRIMARY KEY,
    city_id       uuid        NOT NULL,
    brand_id      uuid        NOT NULL,
    plan          text        NOT NULL,
    period_start  date        NOT NULL,
    period_end    date        NOT NULL,
    order_count   integer     NOT NULL,
    opening_paise bigint      NOT NULL,     -- owed by the brand from earlier weeks (negative) or zero
    lines         jsonb       NOT NULL,     -- line → paise, positive in the brand's favour
    net_paise     bigint      NOT NULL,     -- positive: we pay the brand; negative: the brand owes us
    status        text        NOT NULL CHECK (status IN ('SCHEDULED', 'PAID', 'DUE', 'RECEIVED', 'CARRIED', 'NIL')),
    due_on        date        NOT NULL,
    issued_at     timestamptz NOT NULL,
    settled_at    timestamptz,
    UNIQUE (brand_id, period_start)
);

-- The fee invoice of a statement. Numbers run without gaps per city and financial year (April to March).
CREATE TABLE invoice_counters (
    city_id        uuid    NOT NULL,
    financial_year text    NOT NULL,
    last_number    integer NOT NULL,
    PRIMARY KEY (city_id, financial_year)
);
CREATE TABLE brand_invoices (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    brand_id     uuid        NOT NULL,
    statement_id uuid        NOT NULL UNIQUE REFERENCES brand_statements (id),
    number       text        NOT NULL,
    fees_paise   bigint      NOT NULL CHECK (fees_paise > 0),
    gst_paise    bigint      NOT NULL CHECK (gst_paise >= 0),
    issued_on    date        NOT NULL,
    UNIQUE (city_id, number)
);

-- PAY-05: one per stockist and month, written by the payout run and never changed after it (RPT-01).
CREATE TABLE stockist_earnings (
    id               uuid PRIMARY KEY,
    city_id          uuid        NOT NULL,
    stockist_id      uuid        NOT NULL,
    month            date        NOT NULL,  -- first day of the month
    packed_orders    integer     NOT NULL,
    accuracy_bps     integer,
    on_time_bps      integer,
    units_stored     integer     NOT NULL,
    lines            jsonb       NOT NULL,  -- line → paise
    applied_settings jsonb       NOT NULL,
    gross_paise      bigint      NOT NULL,
    tds_paise        bigint      NOT NULL,
    net_paise        bigint      NOT NULL,
    finalised_at     timestamptz NOT NULL,
    UNIQUE (stockist_id, month)
);

CREATE TABLE payout_runs (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    kind         text        NOT NULL CHECK (kind IN ('BRANDS', 'STOCKISTS')),
    period       text        NOT NULL,
    reason       text        NOT NULL,      -- OPS-01
    run_by       text        NOT NULL,
    sent_count   integer     NOT NULL,
    failed_count integer     NOT NULL,
    total_paise  bigint      NOT NULL,
    created_at   timestamptz NOT NULL
);

CREATE TABLE payouts (
    id           uuid PRIMARY KEY,
    city_id      uuid        NOT NULL,
    brand_id     uuid,
    stockist_id  uuid,
    reference_id uuid        NOT NULL UNIQUE, -- the statement or the earnings it pays
    amount_paise bigint      NOT NULL CHECK (amount_paise > 0),
    status       text        NOT NULL CHECK (status IN ('SENT', 'FAILED')),
    gateway      text        NOT NULL,
    gateway_ref  text,
    failure      text,
    run_id       uuid        NOT NULL,
    updated_at   timestamptz NOT NULL,
    CHECK ((brand_id IS NULL) <> (stockist_id IS NULL))
);
