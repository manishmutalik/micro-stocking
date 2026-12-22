// Every Business setting the code may read. One entry per row of the handover's "Business settings"
// table, plus the settings named inside rules. Module: shared (module 0).
// Values live in the `settings` table (seeded by V2__seed_business_settings.sql), never in code.

package com.microstock.shared.api.settings

/**
 * A Business setting key. Code asks the [SettingsService] for a key; it never hard-codes the value.
 *
 * @property key the key as written in the handover and stored in the `settings` table
 * @property type how the value is stored and read
 * @property usedBy the modules that read it (documentation only)
 * @property openDecision when not null, the value has not been agreed yet: the setting starts
 *   unset and the feature that reads it stays switched off until ops sets it
 * @property choices the allowed values of a [SettingType.CHOICE] setting, empty for every other type
 */
@Suppress("MaxLineLength")
enum class SettingKey(
    val key: String,
    val type: SettingType,
    val usedBy: String,
    val openDecision: String? = null,
    val choices: List<String> = emptyList(),
) {
    PLAN_FULFIL_MONTHLY_FEE("plan.fulfil.monthlyFee", SettingType.MONEY_PAISE, "Payments"),
    PLAN_FULFIL_COMMISSION_PCT("plan.fulfil.commissionPct", SettingType.PERCENT_BPS, "Payments"),
    PLAN_FULFIL_FULFILMENT_FEE("plan.fulfil.fulfilmentFee", SettingType.MONEY_PAISE, "Payments"),
    PLAN_STOREFRONT_MONTHLY_FEE("plan.storefront.monthlyFee", SettingType.MONEY_PAISE, "Payments"),
    PLAN_STOREFRONT_COMMISSION_PCT("plan.storefront.commissionPct", SettingType.PERCENT_BPS, "Payments"),
    PLAN_STOREFRONT_PICK_FEE("plan.storefront.pickFee", SettingType.MONEY_PAISE, "Payments"),
    FEES_DELIVERY_PER_ORDER("fees.deliveryPerOrder", SettingType.MONEY_PAISE, "Orders, Payments"),
    FEES_STORAGE_PER_UNIT_MONTH("fees.storagePerUnitMonth", SettingType.MONEY_PAISE, "Payments"),
    DELIVERY_EXPRESS_FEE("delivery.expressFee", SettingType.MONEY_PAISE, "Orders"),
    DELIVERY_SAME_DAY_WINDOW("delivery.sameDayWindow", SettingType.TIME_WINDOW, "Orders, Dispatch"),
    DELIVERY_SMALL_ORDER_THRESHOLD("delivery.smallOrderThreshold", SettingType.MONEY_PAISE, "Orders"),
    DELIVERY_OTP_REQUIRED_ABOVE("delivery.otpRequiredAbove", SettingType.MONEY_PAISE, "Delivery"),
    CARRIER_MAX_SHARE_PCT("carrier.maxSharePct", SettingType.PERCENT_BPS, "Dispatch"),
    SHELF_LIFE_MIN_MONTHS_AT_INBOUND("shelfLife.minMonthsAtInbound", SettingType.MONTHS, "Catalogue, Inventory"),

    // INV-02 at receiving. The handover reuses minMonthsAtInbound (12) for this; Manish set receiving
    // to 3 months on 2026-12-19, so CAT-01 keeps the 12-month product rule and this is separate.
    SHELF_LIFE_MIN_MONTHS_AT_RECEIVING("shelfLife.minMonthsAtReceiving", SettingType.MONTHS, "Inventory"),
    SHELF_LIFE_MIN_DAYS_AT_DISPATCH("shelfLife.minDaysAtDispatch", SettingType.DAYS, "Inventory"),
    RESERVATION_HOLD_MINUTES("reservation.holdMinutes", SettingType.MINUTES, "Inventory"),
    STOCKIST_RETAINER_MONTHLY("stockist.retainerMonthly", SettingType.MONEY_PAISE, "Payments"),
    STOCKIST_PER_ORDER_PAY("stockist.perOrderPay", SettingType.MONEY_PAISE, "Payments"),
    STOCKIST_ACCURACY_BONUS_PER_ORDER("stockist.accuracyBonusPerOrder", SettingType.MONEY_PAISE, "Payments"),
    STOCKIST_STORAGE_PAY_PER_UNIT_MONTH("stockist.storagePayPerUnitMonth", SettingType.MONEY_PAISE, "Payments"),
    STOCKIST_FIRST_MONTH_GUARANTEE("stockist.firstMonthGuarantee", SettingType.MONEY_PAISE, "Payments"),
    QUALITY_MIN_STOCK_ACCURACY_PCT("quality.minStockAccuracyPct", SettingType.PERCENT_BPS, "Reporting, Payments"),
    QUALITY_MIN_ON_TIME_PACK_PCT("quality.minOnTimePackPct", SettingType.PERCENT_BPS, "Reporting, Payments"),
    AREA_OPEN_MIN_BRANDS("area.openMinBrands", SettingType.COUNT, "Ops console"),
    AREA_OPEN_MIN_ORDERS_PER_BRAND_MONTH("area.openMinOrdersPerBrandMonth", SettingType.COUNT, "Ops console"),
    TDS_STOCKIST_COMMISSION_PCT("tds.stockistCommissionPct", SettingType.PERCENT_BPS, "Payments"),

    // Settings named inside rules rather than in the Business settings table.
    OTP_VALID_MINUTES("otp.validMinutes", SettingType.MINUTES, "Identity (IDN-01)"),
    OTP_MAX_ATTEMPTS("otp.maxAttempts", SettingType.COUNT, "Identity (IDN-01)"),
    OTP_MAX_REQUESTS_PER_HOUR("otp.maxRequestsPerHour", SettingType.COUNT, "Identity (IDN-01)"),
    INVENTORY_LOW_STOCK_UNITS("inventory.lowStockUnits", SettingType.COUNT, "Inventory (LowStock alert, brand portal stock)"),
    SHOPIFY_STOCK_BUFFER("shopify.stockBuffer", SettingType.COUNT, "Shopify integration (SHP-04)"),

    // Shopify flow 4 ("debounced") and the sync queue. The handover names no numbers; values seeded in step 7.
    SHOPIFY_STOCK_SYNC_DELAY_MINUTES("shopify.stockSyncDelayMinutes", SettingType.MINUTES, "Shopify integration (stock out)"),
    SHOPIFY_SYNC_MAX_ATTEMPTS("shopify.syncMaxAttempts", SettingType.COUNT, "Shopify integration (stock and tracking out)"),
    SHOPIFY_SYNC_RETRY_MINUTES("shopify.syncRetryMinutes", SettingType.MINUTES, "Shopify integration (stock and tracking out)"),
    SHOPIFY_LINK_CODE_VALID_MINUTES("shopify.linkCodeValidMinutes", SettingType.MINUTES, "Shopify integration (install)"),

    // DSP-04: trips are planned this long before each slot; it is also the pack deadline and the
    // same-day order cut-off. Manish set 60 minutes on 2026-12-21 (to shorten once packing times are known).
    DISPATCH_PLAN_LEAD_MINUTES("dispatch.planLeadMinutes", SettingType.MINUTES, "Dispatch (DSP-04), Orders (ORD-04 cut-off)"),

    // DSP-01 scoring weights: how much distance, fair rotation and reliability count when choosing a
    // stockist. The handover names the three factors but not their weights; values seeded in step 5.
    DISPATCH_WEIGHT_DISTANCE_PCT("dispatch.weightDistancePct", SettingType.PERCENT_BPS, "Dispatch (DSP-01)"),
    DISPATCH_WEIGHT_FAIR_SHARE_PCT("dispatch.weightFairSharePct", SettingType.PERCENT_BPS, "Dispatch (DSP-01)"),
    DISPATCH_WEIGHT_RELIABILITY_PCT("dispatch.weightReliabilityPct", SettingType.PERCENT_BPS, "Dispatch (DSP-01)"),

    // Capacity of a stockist who has not set their own "most orders per pickup" yet (design K5 default).
    DISPATCH_DEFAULT_MAX_ORDERS_PER_SLOT("dispatch.defaultMaxOrdersPerSlot", SettingType.COUNT, "Dispatch (DSP-01)"),

    // NTF-04: messages are queued and retried. The handover names no numbers; values seeded in step 6.
    NOTIFICATIONS_MAX_ATTEMPTS("notifications.maxAttempts", SettingType.COUNT, "Notifications (NTF-04)"),
    NOTIFICATIONS_RETRY_MINUTES("notifications.retryMinutes", SettingType.MINUTES, "Notifications (NTF-04)"),

    // PAY-07 switch: who collects Storefront payments. Stored on each payment when it starts, so a change
    // only affects new orders (ORD-05). TODO(decision: payment collector): Manish hasn't chosen; NETWORK is the default.
    PAYMENTS_STOREFRONT_COLLECTOR(
        "payments.storefrontCollector",
        SettingType.CHOICE,
        "Payments (PAY-07)",
        choices = listOf("NETWORK", "BRAND"),
    ),

    // Switch: whether the network is an e-commerce operator for GST, and so keeps back tax collected at
    // source from brand payouts. TODO(decision: GST operator): OFF until Manish's accountant confirms.
    GST_ECOMMERCE_OPERATOR("gst.ecommerceOperator", SettingType.CHOICE, "Payments (statements)", choices = listOf("OFF", "ON")),
    GST_TCS_PCT("gst.tcsPct", SettingType.PERCENT_BPS, "Payments (statements, only while gst.ecommerceOperator is ON)"),
    GST_ON_FEES_PCT(
        "gst.onFeesPct",
        SettingType.PERCENT_BPS,
        "Payments (statements)",
        openDecision = "GST rate added to the network's own fees; no GST line is added until set",
    ),

    // PAY-04: days from the end of a statement week (Sunday) to the brand's payout. Design B6 shows 2 (Tuesday).
    BILLING_PAYOUT_DELAY_DAYS("billing.payoutDelayDays", SettingType.DAYS, "Payments (PAY-04)"),
    SUPPORT_AUTO_RESHIP_LIMIT(
        "support.autoReshipLimit",
        SettingType.MONEY_PAISE,
        "Orders (ORD-07)",
        openDecision = "Auto-reship value limit for damaged items; auto-reship stays off until set",
    ),
    OPS_WRITE_OFF_APPROVAL_LIMIT(
        "ops.writeOffApprovalLimit",
        SettingType.MONEY_PAISE,
        "Ops console (OPS-02)",
        openDecision = "Write-off approval limit; every write-off needs admin approval until set",
    ),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** Finds a key by its text form, or null if there is no such setting. */
        fun fromKey(key: String): SettingKey? = byKey[key]
    }
}
