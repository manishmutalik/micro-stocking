-- Settings for the inventory module, added in build step 3.
-- inventory.lowStockUnits: the handover asks for low-stock alerts (module 3 event LowStock, brand
-- portal `stock`) without a threshold. 10 sellable units of a SKU in one area, confirmed by Manish
-- on 2026-12-19; ops can change it.
-- shelfLife.minMonthsAtReceiving: INV-02 at receiving. The handover used shelfLife.minMonthsAtInbound
-- (12 months, also CAT-01's product rule), which would only let a 12-month product in on the day it
-- is made. Manish set receiving to 3 months on 2026-12-19 (ADR 0015).

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('inventory.lowStockUnits',        NULL, '10', 'seed:step-3'), -- LowStock: sellable units per SKU per area
    ('shelfLife.minMonthsAtReceiving', NULL, '3',  'seed:step-3')  -- INV-02: months left when received
ON CONFLICT DO NOTHING;
