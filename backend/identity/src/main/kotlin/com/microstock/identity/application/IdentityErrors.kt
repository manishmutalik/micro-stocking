// Error codes of the identity module. Codes never change once released (apps switch on them).

package com.microstock.identity.application

import com.microstock.shared.api.errors.ErrorCode

/** Identity-specific error codes. */
object IdentityErrors {
    /** IDN-01: wrong code. */
    val OTP_INVALID = ErrorCode("OTP_INVALID", 400)

    /** IDN-01: code older than `otp.validMinutes`, already used, or out of attempts. */
    val OTP_EXPIRED = ErrorCode("OTP_EXPIRED", 400)

    /** IDN-01: too many codes requested for one phone. */
    val OTP_RATE_LIMITED = ErrorCode("OTP_RATE_LIMITED", 429)

    /** IDN-05: the SSO token was refused or the person is not on the staff list. */
    val SSO_REJECTED = ErrorCode("SSO_REJECTED", 401)

    /** IDN-02: an approval was attempted before every check passed. */
    val CHECKS_INCOMPLETE = ErrorCode("CHECKS_INCOMPLETE", 409)
}
