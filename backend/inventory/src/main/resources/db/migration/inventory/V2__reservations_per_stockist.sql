-- Build step 5 (routing and dispatch): an order may be split across stockists (DSP-02) and moved to
-- another stockist (DSP-03, ops overrides), so an order can now have several reservations over its
-- life: at most one open (active, confirmed or picked) per stockist. Released and expired ones stay
-- for the ledger's history (INV-01).

ALTER TABLE reservations DROP CONSTRAINT reservations_order_id_key;
CREATE UNIQUE INDEX reservations_open_per_stockist_idx ON reservations (order_id, stockist_id)
    WHERE status IN ('ACTIVE', 'CONFIRMED', 'PICKED');
CREATE INDEX reservations_order_idx ON reservations (order_id);
