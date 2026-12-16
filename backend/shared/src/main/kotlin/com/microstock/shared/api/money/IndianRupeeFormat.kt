// Formats Money in the Indian numbering system (lakh/crore grouping), e.g. ₹1,25,000.
// Module: shared (module 0). Design system voice rule: Indian currency format.

package com.microstock.shared.api.money

/** Formats [Money] for people: `₹1,25,000` for whole rupees, `₹59.50` when paise are present. */
internal object IndianRupeeFormat {
    private const val LAST_GROUP = 3
    private const val OTHER_GROUPS = 2

    /** Returns the display text for [money]. */
    fun format(money: Money): String {
        val sign = if (money.isNegative) "-" else ""
        val absolute = Math.absExact(money.paise)
        val rupees = absolute / Money.PAISE_PER_RUPEE
        val paise = absolute % Money.PAISE_PER_RUPEE
        val grouped = groupIndian(rupees.toString())
        val fraction = if (paise == 0L) "" else ".${paise.toString().padStart(2, '0')}"
        return "$sign₹$grouped$fraction"
    }

    // The last three digits form one group; every group before them has two digits (12,34,567).
    private fun groupIndian(digits: String): String {
        if (digits.length <= LAST_GROUP) return digits
        val head = digits.dropLast(LAST_GROUP)
        val tail = digits.takeLast(LAST_GROUP)
        val headGroups =
            head
                .reversed()
                .chunked(OTHER_GROUPS)
                .joinToString(",")
                .reversed()
        return "$headGroups,$tail"
    }
}
