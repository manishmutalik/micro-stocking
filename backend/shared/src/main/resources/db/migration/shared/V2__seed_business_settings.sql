-- Seeds every Business setting with the handover's starting value (section "Business settings").
-- Money is in paise, percentages in basis points. These are planning assumptions that ops edit
-- from the console; code never hard-codes them.
-- Settings with a NULL value are open decisions: the feature that reads them stays off until set.

INSERT INTO settings (key, city_id, value, updated_by) VALUES
    ('plan.fulfil.monthlyFee',               NULL, '750000',      'seed:handover'), -- ₹7,500
    ('plan.fulfil.commissionPct',            NULL, '900',         'seed:handover'), -- 9%
    ('plan.fulfil.fulfilmentFee',            NULL, '1800',        'seed:handover'), -- ₹18 per order
    ('plan.storefront.monthlyFee',           NULL, '79900',       'seed:handover'), -- ₹799 (first month free, PAY-03)
    ('plan.storefront.commissionPct',        NULL, '1000',        'seed:handover'), -- 10%
    ('plan.storefront.pickFee',              NULL, '1500',        'seed:handover'), -- ₹15 per order
    ('fees.deliveryPerOrder',                NULL, '5900',        'seed:handover'), -- ₹59
    ('fees.storagePerUnitMonth',             NULL, '300',         'seed:handover'), -- ₹3
    ('delivery.expressFee',                  NULL, '9900',        'seed:handover'), -- ₹99
    ('delivery.sameDayWindow',               NULL, '18:00-21:00', 'seed:handover'), -- per city; global default
    ('delivery.smallOrderThreshold',         NULL, '75000',       'seed:handover'), -- ₹750
    ('delivery.otpRequiredAbove',            NULL, '150000',      'seed:handover'), -- ₹1,500
    ('carrier.maxSharePct',                  NULL, '6000',        'seed:handover'), -- 60%
    ('shelfLife.minMonthsAtInbound',         NULL, '12',          'seed:handover'), -- 12 months
    ('shelfLife.minDaysAtDispatch',          NULL, '45',          'seed:handover'), -- 45 days
    ('reservation.holdMinutes',              NULL, '15',          'seed:handover'), -- 15 minutes
    ('stockist.retainerMonthly',             NULL, '120000',      'seed:handover'), -- ₹1,200
    ('stockist.perOrderPay',                 NULL, '1500',        'seed:handover'), -- ₹15
    ('stockist.accuracyBonusPerOrder',       NULL, '500',         'seed:handover'), -- ₹5
    ('stockist.storagePayPerUnitMonth',      NULL, '200',         'seed:handover'), -- ₹2
    ('stockist.firstMonthGuarantee',         NULL, '300000',      'seed:handover'), -- ₹3,000
    ('quality.minStockAccuracyPct',          NULL, '9800',        'seed:handover'), -- 98%
    ('quality.minOnTimePackPct',             NULL, '9700',        'seed:handover'), -- 97%
    ('area.openMinBrands',                   NULL, '3',           'seed:handover'), -- 3 brands
    ('area.openMinOrdersPerBrandMonth',      NULL, '40',          'seed:handover'), -- 40 orders
    ('tds.stockistCommissionPct',            NULL, '200',         'seed:handover'), -- 2% (section 194H)
    -- Named inside rules:
    ('shopify.stockBuffer',                  NULL, '0',           'seed:handover'), -- SHP-04, default 0
    -- TODO(decision: DSP-04 names dispatch.planLeadMinutes but the handover gives no value)
    ('dispatch.planLeadMinutes',             NULL, NULL,          'seed:handover'),
    -- TODO(decision: auto-reship value limit, ORD-07) auto-reship is off while unset
    ('support.autoReshipLimit',              NULL, NULL,          'seed:handover'),
    -- TODO(decision: write-off approval limit, OPS-02) every write-off needs admin approval while unset
    ('ops.writeOffApprovalLimit',            NULL, NULL,          'seed:handover');
