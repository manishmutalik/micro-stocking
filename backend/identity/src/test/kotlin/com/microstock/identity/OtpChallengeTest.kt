// Unit tests for the OTP rules. Module: identity (module 1). Rules: IDN-01.

package com.microstock.identity

import com.microstock.identity.domain.OtpChallenge
import com.microstock.identity.domain.OtpCheck
import com.microstock.identity.domain.OtpPolicy
import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

class OtpChallengeTest {
    private val policy = OtpPolicy(validFor = Duration.ofMinutes(5), maxAttempts = 5, maxRequestsPerHour = 5)
    private val sentAt = Instant.parse("2026-12-16T10:00:00Z")

    private fun challenge(
        code: String,
        attempts: Int = 0,
        verifiedAt: Instant? = null,
    ): OtpChallenge {
        val id = UUID.randomUUID()
        return OtpChallenge(
            id,
            PhoneNumber.parse("9800000001"),
            OtpPurpose.CUSTOMER,
            OtpChallenge.hash(id, code),
            sentAt.plus(policy.validFor),
            attempts,
            verifiedAt,
        )
    }

    @Test
    fun `the right code within 5 minutes is accepted (IDN-01)`() {
        assertThat(challenge("123456").check("123456", sentAt.plusSeconds(299), policy)).isEqualTo(OtpCheck.ACCEPTED)
    }

    @Test
    fun `a code is dead after 5 minutes (IDN-01)`() {
        assertThat(challenge("123456").check("123456", sentAt.plus(Duration.ofMinutes(5)), policy)).isEqualTo(OtpCheck.EXPIRED)
    }

    @Test
    fun `after 5 attempts even the right code is refused (IDN-01)`() {
        assertThat(challenge("123456", attempts = 4).check("123456", sentAt, policy)).isEqualTo(OtpCheck.ACCEPTED)
        assertThat(challenge("123456", attempts = 5).check("123456", sentAt, policy)).isEqualTo(OtpCheck.TOO_MANY_ATTEMPTS)
    }

    @Test
    fun `a wrong code is reported as wrong, and a used code can't be reused (IDN-01)`() {
        assertThat(challenge("123456").check("654321", sentAt, policy)).isEqualTo(OtpCheck.WRONG_CODE)
        assertThat(challenge("123456", verifiedAt = sentAt).check("123456", sentAt, policy)).isEqualTo(OtpCheck.ALREADY_USED)
    }

    @Test
    fun `codes are 6 digits and the stored hash never contains the code`() {
        val code = OtpChallenge.newCode()
        assertThat(code).hasSize(6).containsOnlyDigits()
        assertThat(OtpChallenge.hash(UUID.randomUUID(), code)).doesNotContain(code).hasSize(64)
    }
}
