-- Settings for statements, stockist earnings and payouts (module 7), added in build step 8.
-- The first two are switches for decisions Manish has not made yet (asked for as switches on 2026-12-22);
-- see docs/open-decisions.md and ADR 0019.
-- payments.storefrontCollector (PAY-07): NETWORK = customers pay the network, which pays brands weekly;
--   BRAND = customers pay the brand's own gateway account, and the network invoices its fees. New orders only.
-- gst.ecommerceOperator: ON = the network keeps back GST collected at source (gst.tcsPct) from brand payouts.
-- gst.tcsPct: 0.5 %, my reading of the current rate; to be confirmed by Manish's accountant before switching on.
-- gst.onFeesPct: unset, so statements carry no GST on the network's own fees until the accountant confirms it.
-- billing.payoutDelayDays: 2 days after the week ends (design B6: weeks paid out on Tuesday).

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('payments.storefrontCollector', NULL, 'NETWORK', 'seed:step-8'),
    ('gst.ecommerceOperator',        NULL, 'OFF',     'seed:step-8'),
    ('gst.tcsPct',                   NULL, '50',      'seed:step-8'),
    ('gst.onFeesPct',                NULL, NULL,      'seed:step-8'),
    ('billing.payoutDelayDays',      NULL, '2',       'seed:step-8')
ON CONFLICT DO NOTHING;
