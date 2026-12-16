// Whether a stockist application may be approved. Module: identity (module 1). Rules: IDN-02.

package com.microstock.identity.domain

import com.microstock.identity.api.StockistCheck

/** Review state of one verification check. `MISSING` means no document has been uploaded yet. */
enum class CheckStatus { MISSING, PENDING, APPROVED, REJECTED }

/**
 * The five checks of one stockist and what they allow.
 *
 * @param statuses review state per check; checks not in the map count as [CheckStatus.MISSING]
 */
class StockistVerification(
    statuses: Map<StockistCheck, CheckStatus>,
) {
    /** Every check with its state, in the order the apps show them. */
    val checks: Map<StockistCheck, CheckStatus> = StockistCheck.entries.associateWith { statuses[it] ?: CheckStatus.MISSING }

    /** How many of the five checks are approved, e.g. for "4 of 5 checks". */
    val approvedCount: Int get() = checks.values.count { it == CheckStatus.APPROVED }

    /**
     * IDN-02: a stockist can be approved (and so assigned stock or orders) only when every check is
     * approved: ID, address, police verification, society NOC and FSSAI registration.
     */
    val canApprove: Boolean get() = checks.values.all { it == CheckStatus.APPROVED }

    /** The checks still standing between the stockist and approval. */
    val outstanding: List<StockistCheck> get() = checks.filterValues { it != CheckStatus.APPROVED }.keys.toList()
}
