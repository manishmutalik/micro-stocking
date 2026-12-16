// Phone OTP sign-in, staff single sign-on and token refresh.
// Module: identity (module 1). Rules: IDN-01 (OTP limits), IDN-05 (staff only through SSO).

package com.microstock.identity.application

import com.microstock.identity.IdentityProperties
import com.microstock.identity.domain.OtpChallenge
import com.microstock.identity.domain.OtpCheck
import com.microstock.identity.domain.OtpPolicy
import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber
import com.microstock.identity.infrastructure.JdbcOtpChallenges
import com.microstock.identity.infrastructure.JdbcStaffUsers
import com.microstock.identity.infrastructure.JdbcUsers
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * A code was sent.
 *
 * @property challengeId pass back with the code to verify it
 * @property devCode the code itself, only when `microstock.identity.otp.dev-echo` is on (local development)
 */
data class OtpRequested(
    val challengeId: UUID,
    val expiresAt: Instant,
    val devCode: String?,
)

/** Signs people in. */
@Service
class SignInService(
    private val users: JdbcUsers,
    private val challenges: JdbcOtpChallenges,
    private val staff: JdbcStaffUsers,
    private val sessionTokens: SessionTokens,
    private val otpSender: OtpSender,
    private val staffVerifier: StaffIdentityVerifier,
    private val settings: SettingsService,
    private val audit: AuditLog,
    private val properties: IdentityProperties,
    private val clock: Clock,
) {
    /**
     * Sends a new OTP to [phoneText].
     *
     * IDN-01: refused once the phone has asked for `otp.maxRequestsPerHour` codes in the last hour,
     * so nobody can flood a number with SMS or farm codes.
     *
     * @throws com.microstock.shared.api.errors.ValidationException if the phone number is invalid
     * @throws DomainException with OTP_RATE_LIMITED when the hourly limit is reached
     */
    @Transactional
    fun requestOtp(
        phoneText: String,
        purpose: OtpPurpose,
    ): OtpRequested {
        val phone = PhoneNumber.parse(phoneText)
        val policy = policy()
        val now = Instant.now(clock)
        if (challenges.countSince(phone, now.minus(ONE_HOUR)) >= policy.maxRequestsPerHour) {
            throw DomainException(
                IdentityErrors.OTP_RATE_LIMITED,
                "Too many codes requested for this number. Please try again in an hour.",
            )
        }
        val id = UUID.randomUUID()
        val code = OtpChallenge.newCode()
        // IDN-01: valid for `otp.validMinutes` (Business settings).
        val challenge = OtpChallenge(id, phone, purpose, OtpChallenge.hash(id, code), now.plus(policy.validFor), 0, null)
        challenges.insert(challenge)
        otpSender.send(phone, code, purpose)
        return OtpRequested(id, challenge.expiresAt, code.takeIf { properties.otp.devEcho })
    }

    /**
     * Checks a code and, if right, signs the person in.
     *
     * IDN-01: every try counts; after `otp.maxAttempts` wrong tries or `otp.validMinutes` the code is dead.
     *
     * @throws DomainException with OTP_INVALID (wrong code) or OTP_EXPIRED (expired, used or out of tries)
     */
    @Transactional(noRollbackFor = [DomainException::class])
    fun verifyOtp(
        challengeId: UUID,
        code: String,
    ): SignInResult {
        val challenge = challenges.findForUpdate(challengeId) ?: throw expired()
        val now = Instant.now(clock)
        when (challenge.check(code.trim(), now, policy())) {
            OtpCheck.ACCEPTED -> challenges.recordAttempt(challengeId, verifiedAt = now)
            OtpCheck.WRONG_CODE -> {
                challenges.recordAttempt(challengeId, verifiedAt = null)
                throw DomainException(IdentityErrors.OTP_INVALID, "That code is not right. Please check the SMS and try again.")
            }
            OtpCheck.EXPIRED, OtpCheck.TOO_MANY_ATTEMPTS, OtpCheck.ALREADY_USED -> throw expired()
        }
        val user = users.findOrCreate(challenge.phone)
        return sessionTokens.forPhoneUser(user, challenge.purpose, kind = "OTP")
    }

    /**
     * Signs a staff member in with an ID token from Google Workspace or Microsoft Entra.
     *
     * IDN-05: this is the only way staff get a token; there are no staff passwords. The verified
     * email must belong to an active row in `staff_users`, whose roles (ops, admin) go in the token.
     *
     * @throws DomainException with SSO_REJECTED if the token is refused or the person is not active staff
     */
    @Transactional
    fun staffSignIn(
        provider: SsoProvider,
        idToken: String,
    ): SignInResult {
        val identity = staffVerifier.verify(provider, idToken)
        val member = staff.findByEmail(identity.email)
        if (member == null || !member.active) {
            throw DomainException(IdentityErrors.SSO_REJECTED, "This account is not on the operations staff list.")
        }
        val now = Instant.now(clock)
        staff.recordSignIn(member.id, provider.name, identity.subject, now)
        val principal = AuthenticatedUser(member.id, member.roles.mapNotNull(Role::fromClaim).toSet(), member.cityId)
        audit.record(
            AuditEntry(AuditCategory.ACCESS, "staff.signed-in", "StaffUser", member.id.toString(), principal.auditLabel(), member.cityId),
        )
        return sessionTokens.issue(principal, kind = "STAFF_SSO")
    }

    /**
     * Issues a fresh token for a phone user, re-reading their brand or stockist scope. Apps call this
     * right after a brand sign-up or stockist application, so the new scope is in the token.
     * Staff tokens are not refreshed: staff sign in again through SSO (IDN-05).
     *
     * @throws DomainException with FORBIDDEN for staff tokens
     */
    @Transactional
    fun refresh(current: AuthenticatedUser): SignInResult {
        val purpose =
            when {
                Role.BRAND_USER in current.roles -> OtpPurpose.BRAND
                Role.STOCKIST in current.roles -> OtpPurpose.STOCKIST
                Role.CUSTOMER in current.roles -> OtpPurpose.CUSTOMER
                else -> throw DomainException(
                    com.microstock.shared.api.errors.ErrorCode.FORBIDDEN,
                    "Staff tokens are renewed by signing in again.",
                )
            }
        val user = users.find(current.userId) ?: throw expired()
        return sessionTokens.forPhoneUser(user, purpose, kind = "REFRESH")
    }

    private fun policy() =
        OtpPolicy(
            validFor = Duration.ofMinutes(settings.number(SettingKey.OTP_VALID_MINUTES).toLong()),
            maxAttempts = settings.number(SettingKey.OTP_MAX_ATTEMPTS),
            maxRequestsPerHour = settings.number(SettingKey.OTP_MAX_REQUESTS_PER_HOUR),
        )

    private fun expired() = DomainException(IdentityErrors.OTP_EXPIRED, "This code has expired. Please ask for a new one.")

    private companion object {
        val ONE_HOUR: Duration = Duration.ofHours(1)
    }
}
