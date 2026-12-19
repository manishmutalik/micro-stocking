-- Settings for the inventory module, added in build step 3.
-- The handover asks for low-stock alerts (module 3 event LowStock, brand portal `stock`) without a
-- threshold. 10 sellable units of a SKU in one area is a starting value chosen in step 3 (ADR 0015);
-- ops can change it, and it is listed in docs/open-decisions.md.

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('inventory.lowStockUnits', NULL, '10', 'seed:step-3') -- LowStock: sellable units per SKU per area
ON CONFLICT DO NOTHING;
