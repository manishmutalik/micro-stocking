-- Settings for the Shopify integration (module 9), added in build step 7. The handover asks for
-- debounced stock pushes (flow 4) and names shopify.stockBuffer (SHP-04, seeded in V2), but gives no other
-- numbers; these are my starting values, editable by ops and listed in docs/open-decisions.md.
-- shopify.stockSyncDelayMinutes: stock changes are gathered for this long before one push per shop and city.
-- shopify.syncMaxAttempts / shopify.syncRetryMinutes: tries of a stock or tracking write before it goes to the
--   ops exceptions inbox; the wait grows with each try (1x, 2x, 3x ...).
-- shopify.linkCodeValidMinutes: how long a brand's connection code works.

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('shopify.stockSyncDelayMinutes', NULL, '1',  'seed:step-7'),
    ('shopify.syncMaxAttempts',       NULL, '5',  'seed:step-7'),
    ('shopify.syncRetryMinutes',      NULL, '2',  'seed:step-7'),
    ('shopify.linkCodeValidMinutes',  NULL, '30', 'seed:step-7')
ON CONFLICT DO NOTHING;
