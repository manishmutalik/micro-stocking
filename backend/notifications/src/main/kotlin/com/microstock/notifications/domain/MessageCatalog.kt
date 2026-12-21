// Every message the network sends and the values each one can fill in. Templates (editable by admins)
// may use only these placeholders, so an edit can never ask for a value the code doesn't provide.
// Module: notifications (module 8). Rules: NTF-01, NTF-03.

package com.microstock.notifications.domain

/** The messages and their placeholders, keyed like the templates (`<event>.<audience>`). */
object MessageCatalog {
    private val ORDER = setOf("brandName", "orderCode", "total", "itemCount", "slotLabel", "trackingUrl", "portalUrl")
    private val STOCK = setOf("brandName", "skuName", "units", "threshold", "areaName", "portalUrl", "opsUrl")
    private val BATCH = setOf("brandName", "skuName", "batchNumber", "units", "expiryDate", "stockistName", "portalUrl", "opsUrl")

    /** Placeholders per message key. */
    val PLACEHOLDERS: Map<String, Set<String>> =
        mapOf(
            "order_paid.customer" to ORDER,
            "order_paid.brand" to ORDER,
            "stockist_assigned.stockist" to setOf("orderCode", "units", "packBy", "brandName"),
            "out_for_delivery.customer" to ORDER,
            "delivery_failed.customer" to ORDER + setOf("cause", "payer", "opsUrl"),
            "delivery_failed.brand" to ORDER + setOf("cause", "payer", "opsUrl"),
            "delivery_failed.ops" to ORDER + setOf("cause", "payer", "opsUrl"),
            "low_stock.brand" to STOCK,
            "low_stock.ops" to STOCK,
            "batch_near_expiry.brand" to BATCH,
            "batch_near_expiry.stockist" to BATCH,
            "batch_near_expiry.ops" to BATCH,
            "assignment_failed.customer" to ORDER + setOf("reason", "opsUrl"),
            "assignment_failed.ops" to ORDER + setOf("reason", "opsUrl"),
            "pack_deadline_missed.stockist" to setOf("orderCode", "packBy"),
            "statement_issued.brand" to setOf("period", "amount", "portalUrl"),
            "payout_sent.stockist" to setOf("period", "amount"),
            "otp.user" to setOf("code", "minutes"),
        )

    /** The placeholders [key] may use (none for an unknown key). */
    fun placeholdersOf(key: String): Set<String> = PLACEHOLDERS[key].orEmpty()
}
