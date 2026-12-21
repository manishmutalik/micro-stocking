-- The ops exceptions inbox (handover module 12 `exceptions`): one list of everything that needs a
-- person: failed assignments, missed pack deadlines, failed deliveries, stock mismatches, customer
-- issues (and Shopify sync errors from step 7). Modules raise and resolve entries in their own
-- transactions through shared's ExceptionsInbox, the same way they write the audit log.
-- OPS-03: the inbox is ordered by due_at (deliveries due in the current slot first).

CREATE TABLE ops_exceptions (
    id               uuid PRIMARY KEY,
    city_id          uuid        NOT NULL,
    kind             text        NOT NULL CHECK (kind IN ('ASSIGNMENT_FAILED', 'PACK_DEADLINE_MISSED', 'DELIVERY_FAILED',
                                     'STOCK_MISMATCH', 'CUSTOMER_ISSUE', 'SHOPIFY_SYNC')),
    status           text        NOT NULL CHECK (status IN ('OPEN', 'RESOLVED')),
    module           text        NOT NULL,          -- the module that raised it
    reference_type   text        NOT NULL,          -- e.g. Order, Trip, InboundNote, StockCount
    reference_id     text        NOT NULL,
    order_id         uuid,                          -- set when the exception is about one order
    title            text        NOT NULL,
    detail           text        NOT NULL,
    due_at           timestamptz,                   -- when the customer's delivery is due; null = not urgent
    suggested_action text        NOT NULL,          -- code the ops console maps to a button
    suggested_label  text        NOT NULL,          -- e.g. "Reassign to Meera"
    data             jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at       timestamptz NOT NULL DEFAULT now(),
    resolved_at      timestamptz,
    resolved_by      text,
    resolution       text
);
-- One open entry per problem: raising the same problem again updates the open entry.
CREATE UNIQUE INDEX ops_exceptions_open_unique ON ops_exceptions (kind, reference_type, reference_id) WHERE status = 'OPEN';
CREATE INDEX ops_exceptions_inbox_idx ON ops_exceptions (city_id, status, due_at NULLS LAST, created_at);

-- OPS-01: resolving an exception, assigning orders and booking trips are audited as OPERATIONS.
ALTER TABLE audit_log DROP CONSTRAINT IF EXISTS audit_log_category_check;
ALTER TABLE audit_log ADD CONSTRAINT audit_log_category_check
    CHECK (category IN ('STOCK', 'MONEY', 'SETTINGS', 'APPROVALS', 'ACCESS', 'OPERATIONS'));
