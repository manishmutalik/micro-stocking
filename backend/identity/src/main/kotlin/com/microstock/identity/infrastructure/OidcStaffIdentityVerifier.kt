// Verifies Google Workspace and Microsoft Entra ID tokens for staff sign-in.
// Module: identity (module 1). Rules: IDN-05 (staff sign in only through single sign-on).

package com.microstock.identity.infrastructure

import com.microstock.identity.IdentityProperties
import com.microstock.identity.application.IdentityErrors
import com.microstock.identity.application.SsoProvider
import com.microstock.identity.application.StaffIdentityVerifier
import com.microstock.identity.application.VerifiedStaffIdentity
import com.microstock.shared.api.errors.DomainException
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder

/**
 * Checks signature (provider's published keys), issuer, audience and expiry, then reads the
 * verified email. Providers without configuration are refused.
 *
 * @param decoders one decoder per provider; by default built lazily from the providers' key URLs,
 *   tests pass decoders that trust a local key
 */
class OidcStaffIdentityVerifier(
    private val properties: IdentityProperties,
    decoders: Map<SsoProvider, Lazy<JwtDecoder>>? = null,
) : StaffIdentityVerifier {
    private val decoders: Map<SsoProvider, Lazy<JwtDecoder>> = decoders ?: defaultDecoders()

    override fun verify(
        provider: SsoProvider,
        idToken: String,
    ): VerifiedStaffIdentity =
        when (provider) {
            SsoProvider.DEV -> verifyDev(idToken)
            SsoProvider.GOOGLE, SsoProvider.MICROSOFT -> verifyOidc(provider, idToken)
        }

    private fun verifyOidc(
        provider: SsoProvider,
        idToken: String,
    ): VerifiedStaffIdentity {
        val decoder = decoders[provider] ?: throw rejected("$provider sign-in is not configured")
        val jwt =
            try {
                decoder.value.decode(idToken)
            } catch (e: JwtException) {
                throw rejected("The sign-in token was not accepted: ${e.message}", e)
            }
        val email =
            when (provider) {
                SsoProvider.GOOGLE -> jwt.getClaimAsString("email")?.takeIf { jwt.getClaimAsBoolean("email_verified") == true }
                else -> jwt.getClaimAsString("email") ?: jwt.getClaimAsString("preferred_username")
            } ?: throw rejected("The sign-in token has no verified email")
        return VerifiedStaffIdentity(provider, email, requireNotNull(jwt.subject))
    }

    // Local development only: lets developers sign in as a listed staff member without a real IdP.
    private fun verifyDev(idToken: String): VerifiedStaffIdentity {
        if (!properties.sso.devEnabled || !idToken.startsWith(DEV_PREFIX)) throw rejected("Dev sign-in is switched off")
        val email = idToken.removePrefix(DEV_PREFIX)
        return VerifiedStaffIdentity(SsoProvider.DEV, email, email)
    }

    private fun defaultDecoders(): Map<SsoProvider, Lazy<JwtDecoder>> {
        val result = mutableMapOf<SsoProvider, Lazy<JwtDecoder>>()
        val google = properties.sso.google
        if (google.clientId.isNotBlank()) {
            result[SsoProvider.GOOGLE] = lazy { googleDecoder(google) }
        }
        val microsoft = properties.sso.microsoft
        if (microsoft.clientId.isNotBlank() && microsoft.tenantId.isNotBlank()) {
            result[SsoProvider.MICROSOFT] = lazy { microsoftDecoder(microsoft) }
        }
        return result
    }

    companion object {
        /** Prefix of local-only dev tokens: `dev:ops@example.com`. */
        const val DEV_PREFIX = "dev:"

        private const val GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs"
        private val GOOGLE_ISSUERS = setOf("accounts.google.com", "https://accounts.google.com")

        /** Validators for a Google ID token: expiry, issuer, audience and Workspace domain. */
        fun googleValidator(google: IdentityProperties.Google): OAuth2TokenValidator<Jwt> =
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefault(),
                claim("iss") { it in GOOGLE_ISSUERS },
                audience(google.clientId),
                claim("hd") { google.hostedDomains.isEmpty() || it in google.hostedDomains },
            )

        /** Validators for a Microsoft Entra ID token: expiry, the organisation's tenant, audience. */
        fun microsoftValidator(microsoft: IdentityProperties.Microsoft): OAuth2TokenValidator<Jwt> =
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefault(),
                claim("iss") { it == "https://login.microsoftonline.com/${microsoft.tenantId}/v2.0" },
                audience(microsoft.clientId),
            )

        private fun googleDecoder(google: IdentityProperties.Google): JwtDecoder =
            NimbusJwtDecoder.withJwkSetUri(GOOGLE_KEYS).build().apply { setJwtValidator(googleValidator(google)) }

        private fun microsoftDecoder(microsoft: IdentityProperties.Microsoft): JwtDecoder =
            NimbusJwtDecoder
                .withJwkSetUri("https://login.microsoftonline.com/${microsoft.tenantId}/discovery/v2.0/keys")
                .build()
                .apply { setJwtValidator(microsoftValidator(microsoft)) }

        private fun audience(clientId: String) =
            OAuth2TokenValidator<Jwt> { jwt ->
                if (clientId in jwt.audience.orEmpty()) ok() else fail("Token was issued for another application")
            }

        private fun claim(
            name: String,
            accept: (String?) -> Boolean,
        ) = OAuth2TokenValidator<Jwt> { jwt ->
            if (accept(jwt.getClaimAsString(name))) ok() else fail("Claim '$name' is not allowed")
        }

        private fun ok() = OAuth2TokenValidatorResult.success()

        private fun fail(message: String) =
            OAuth2TokenValidatorResult.failure(
                org.springframework.security.oauth2.core
                    .OAuth2Error("invalid_token", message, null),
            )

        private fun rejected(
            message: String,
            cause: Throwable? = null,
        ) = DomainException(IdentityErrors.SSO_REJECTED, message, cause = cause)
    }
}
