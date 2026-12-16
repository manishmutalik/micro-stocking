// Sign-in endpoints: phone OTP, staff single sign-on, token refresh, and GET /me.
// Module: identity (module 1). Rules: IDN-01, IDN-05.

package com.microstock.identity.web

import com.microstock.identity.application.MeService
import com.microstock.identity.application.MeView
import com.microstock.identity.application.OtpRequested
import com.microstock.identity.application.SignInResult
import com.microstock.identity.application.SignInService
import com.microstock.identity.application.SsoProvider
import com.microstock.identity.domain.OtpPurpose
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

/**
 * Body of `POST /auth/otp/request`.
 *
 * @property phone 10-digit Indian mobile number, with or without +91
 * @property purpose `CUSTOMER`, `STOCKIST` (applicants and stockists) or `BRAND` (brand portal)
 */
data class OtpRequestBody(
    @field:NotBlank(message = "Please enter your mobile number.") val phone: String,
    val purpose: OtpPurpose,
)

/** Body of `POST /auth/otp/verify`. */
data class OtpVerifyBody(
    val challengeId: UUID,
    @field:NotBlank(message = "Please enter the code from the SMS.") val code: String,
)

/**
 * Body of `POST /auth/staff/sso`.
 *
 * @property idToken the ID token the provider's sign-in button returned
 */
data class StaffSsoBody(
    val provider: SsoProvider,
    @field:NotBlank val idToken: String,
)

/**
 * A signed-in session.
 *
 * @property token send as `Authorization: Bearer <token>`
 * @property brandId set for brand users who belong to a brand (IDN-03 scope)
 * @property stockistId set for stockists and applicants with a profile (IDN-03 scope)
 */
data class TokenResponse(
    val token: String,
    val expiresAt: Instant,
    val userId: UserId,
    val roles: List<String>,
    val cityId: CityId?,
    val brandId: BrandId?,
    val stockistId: StockistId?,
)

/** Sign-in and profile endpoints. */
@RestController
@RequestMapping("/api/v1")
class AuthController(
    private val signIn: SignInService,
    private val me: MeService,
) {
    /**
     * Sends a 6-digit code to the phone (IDN-01: valid `otp.validMinutes`, rate-limited per phone).
     *
     * @throws com.microstock.shared.api.errors.DomainException OTP_RATE_LIMITED (429) after too many requests
     */
    @PostMapping("/auth/otp/request")
    fun requestOtp(
        @Valid @RequestBody body: OtpRequestBody,
    ): OtpRequested = signIn.requestOtp(body.phone, body.purpose)

    /**
     * Checks the code and returns a token (IDN-01: at most `otp.maxAttempts` tries).
     *
     * @throws com.microstock.shared.api.errors.DomainException OTP_INVALID or OTP_EXPIRED (400)
     */
    @PostMapping("/auth/otp/verify")
    fun verifyOtp(
        @Valid @RequestBody body: OtpVerifyBody,
    ): TokenResponse = signIn.verifyOtp(body.challengeId, body.code).toResponse()

    /**
     * Staff sign-in with a Google Workspace or Microsoft Entra ID token (IDN-05: the only way in for staff).
     *
     * @throws com.microstock.shared.api.errors.DomainException SSO_REJECTED (401)
     */
    @PostMapping("/auth/staff/sso")
    fun staffSso(
        @Valid @RequestBody body: StaffSsoBody,
    ): TokenResponse = signIn.staffSignIn(body.provider, body.idToken).toResponse()

    /** Re-issues the caller's token with their current brand or stockist scope (after sign-up or applying). */
    @PostMapping("/auth/refresh")
    fun refresh(): TokenResponse = signIn.refresh(CurrentUser.require()).toResponse()

    /** Profile, roles and permissions of the signed-in caller. */
    @GetMapping("/me")
    fun me(): MeView = me.me(CurrentUser.require())

    private fun SignInResult.toResponse() =
        TokenResponse(token, expiresAt, user.userId, user.roles.map { it.claimValue }.sorted(), user.cityId, user.brandId, user.stockistId)
}
