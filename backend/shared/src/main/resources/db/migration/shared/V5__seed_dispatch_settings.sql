-- Settings for routing and dispatch (module 5), added in build step 5.
-- dispatch.planLeadMinutes (DSP-04): Manish set 60 minutes on 2026-12-21. Trips are planned 60 minutes
--   before each slot, which is also the pack deadline and the same-day order cut-off (orders close at
--   5 pm for the 6-9 pm window). Editable; expected to shorten once real packing times are known.
-- dispatch.weight*Pct (DSP-01): the handover names distance, fair rotation and reliability but no
--   weights. Seeded 30% / 50% / 20% so fair rotation leads (the DSP-01 acceptance test asks for shares
--   within 10% of each other); ops can change them. Listed in docs/open-decisions.md.
-- dispatch.defaultMaxOrdersPerSlot: capacity of a stockist who hasn't set availability yet; 10 is the
--   default the stockist app's availability screen (design K5) shows. Listed in docs/open-decisions.md.

UPDATE settings SET value = '60', updated_by = 'seed:step-5 (Manish, 2026-12-21)', updated_at = now()
WHERE key = 'dispatch.planLeadMinutes' AND city_id IS NULL AND value IS NULL;

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('dispatch.weightDistancePct',        NULL, '3000', 'seed:step-5'), -- DSP-01: 30%
    ('dispatch.weightFairSharePct',       NULL, '5000', 'seed:step-5'), -- DSP-01: 50%
    ('dispatch.weightReliabilityPct',     NULL, '2000', 'seed:step-5'), -- DSP-01: 20%
    ('dispatch.defaultMaxOrdersPerSlot',  NULL, '10',   'seed:step-5')  -- orders per slot until the stockist sets it
ON CONFLICT DO NOTHING;
