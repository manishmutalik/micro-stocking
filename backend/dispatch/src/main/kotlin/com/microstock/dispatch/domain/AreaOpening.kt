// When a delivery area may open. Module: dispatch (module 5). Rule: DSP-07.

package com.microstock.dispatch.domain

/**
 * The DSP-07 check for opening an area.
 *
 * @property qualifyingBrands brands committed to at least the minimum orders a month
 * @property reasons what is missing, in plain words; empty when the area may open
 */
data class AreaOpeningCheck(
    val qualifyingBrands: Int,
    val requiredBrands: Int,
    val approvedStockists: Int,
    val reasons: List<String>,
) {
    /** True when every DSP-07 condition holds. */
    val canOpen: Boolean get() = reasons.isEmpty()
}

/** DSP-07 as a pure function. */
object AreaOpening {
    /**
     * DSP-07: an area opens only with at least [minBrands] (`area.openMinBrands`) brands committed to
     * [minOrdersPerBrandMonth] (`area.openMinOrdersPerBrandMonth`) orders a month, and at least one
     * approved stockist.
     *
     * @param commitments each committed brand's promised orders a month
     */
    fun check(
        commitments: List<Int>,
        minBrands: Int,
        minOrdersPerBrandMonth: Int,
        approvedStockists: Int,
    ): AreaOpeningCheck {
        val qualifying = commitments.count { it >= minOrdersPerBrandMonth }
        val reasons = mutableListOf<String>()
        if (qualifying < minBrands) {
            reasons += "Needs $minBrands brands committed to $minOrdersPerBrandMonth orders a month; has $qualifying."
        }
        if (approvedStockists < 1) reasons += "Needs at least one approved stockist in the area."
        return AreaOpeningCheck(qualifying, minBrands, approvedStockists, reasons)
    }
}
