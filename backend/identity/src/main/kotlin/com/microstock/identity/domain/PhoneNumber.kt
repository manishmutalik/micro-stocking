// An Indian mobile number in one canonical form, so the same person always maps to one account.
// Module: identity (module 1). Rules: IDN-01 (OTPs are rate-limited per phone number).

package com.microstock.identity.domain

import com.microstock.shared.api.errors.ValidationException

/**
 * A mobile number written as `+91` followed by 10 digits starting 6–9 (Indian mobile numbers).
 * Spaces, dashes, a leading 0 or a missing `+91` are tidied away when parsing.
 */
@JvmInline
value class PhoneNumber private constructor(
    val value: String,
) {
    override fun toString(): String = value

    /** The number with all but the last 4 digits hidden, for logs and audit entries. */
    fun masked(): String = "+91******" + value.takeLast(VISIBLE_DIGITS)

    companion object {
        private val MOBILE = Regex("^[6-9][0-9]{9}$")
        private const val VISIBLE_DIGITS = 4
        private const val NATIONAL_DIGITS = 10

        /**
         * Parses what a person typed.
         *
         * @throws ValidationException if it is not a 10-digit Indian mobile number
         */
        fun parse(text: String): PhoneNumber {
            val digits = text.filter(Char::isDigit)
            val national =
                when {
                    digits.length == NATIONAL_DIGITS -> digits
                    digits.length == NATIONAL_DIGITS + 2 && digits.startsWith("91") -> digits.drop(2)
                    digits.length == NATIONAL_DIGITS + 1 && digits.startsWith("0") -> digits.drop(1)
                    else -> digits
                }
            if (!MOBILE.matches(national)) {
                throw ValidationException("Please enter a 10-digit mobile number.", mapOf("field" to "phone"))
            }
            return PhoneNumber("+91$national")
        }
    }
}
