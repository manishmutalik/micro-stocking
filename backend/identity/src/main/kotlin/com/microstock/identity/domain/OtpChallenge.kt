// The rules of one phone OTP: how long it lives and how many tries it allows.
// Module: identity (module 1). Rules: IDN-01.

package com.microstock.identity.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Who is signing in with the OTP; decides which role the token gets. */
enum class OtpPurpose { CUSTOMER, STOCKIST, BRAND }

/** The outcome of checking a code. */
enum class OtpCheck { ACCEPTED, WRONG_CODE, EXPIRED, TOO_MANY_ATTEMPTS, ALREADY_USED }

/**
 * IDN-01 limits, read from Business settings by the caller.
 *
 * @property validFor `otp.validMinutes`: how long a code may be used
 * @property maxAttempts `otp.maxAttempts`: wrong guesses allowed before the code is dead
 * @property maxRequestsPerHour `otp.maxRequestsPerHour`: codes one phone may ask for in an hour
 */
data class OtpPolicy(
    val validFor: Duration,
    val maxAttempts: Int,
    val maxRequestsPerHour: Int,
)

/**
 * One OTP sent to one phone.
 *
 * @property codeHash SHA-256 of the challenge ID and code; the code itself is never stored
 * @property attempts how many codes have been tried so far
 */
data class OtpChallenge(
    val id: UUID,
    val phone: PhoneNumber,
    val purpose: OtpPurpose,
    val codeHash: String,
    val expiresAt: Instant,
    val attempts: Int,
    val verifiedAt: Instant?,
) {
    /**
     * Checks [code] at time [now].
     *
     * IDN-01: a code is good for `otp.validMinutes` and allows at most `otp.maxAttempts` tries, so a
     * 6-digit code can't be guessed by brute force. The caller records the attempt whatever the result.
     */
    fun check(
        code: String,
        now: Instant,
        policy: OtpPolicy,
    ): OtpCheck =
        when {
            verifiedAt != null -> OtpCheck.ALREADY_USED
            attempts >= policy.maxAttempts -> OtpCheck.TOO_MANY_ATTEMPTS
            !now.isBefore(expiresAt) -> OtpCheck.EXPIRED
            !MessageDigest.isEqual(hash(id, code).toByteArray(), codeHash.toByteArray()) -> OtpCheck.WRONG_CODE
            else -> OtpCheck.ACCEPTED
        }

    companion object {
        /** Codes are 6 digits: the usual SMS OTP length, short enough to type, long enough with IDN-01's attempt cap. */
        const val CODE_DIGITS = 6

        private val random = SecureRandom()

        /** A new random code, zero-padded to [CODE_DIGITS] digits. */
        fun newCode(): String = (0 until CODE_DIGITS).joinToString("") { random.nextInt(DECIMAL).toString() }

        /** The stored hash of [code] for challenge [id]. Salting with the ID stops one hash matching another challenge. */
        fun hash(
            id: UUID,
            code: String,
        ): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest("$id:$code".toByteArray())
                .joinToString("") { "%02x".format(it) }

        private const val DECIMAL = 10
    }
}
