-- Build step 5: the dispatch module now chooses who packs each order (DSP-01) and may split it across
-- stockists (DSP-02) or move it (DSP-03), so the order no longer stores one stockist or reservation.
-- Dispatch's `assignments` and inventory's `reservations` hold them, keyed by order ID.

ALTER TABLE orders DROP COLUMN stockist_id;
ALTER TABLE orders DROP COLUMN reservation_id;
