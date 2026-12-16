// Signs and verifies JWTs with an HMAC key. Module: shared (module 0).
// See docs/decisions/0005-jwt-auth-and-roles.md.

package com.microstock.shared.infrastructure.auth

import com.microstock.shared.SharedProperties
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.auth.IssuedToken
import com.microstock.shared.api.auth.TokenIssuer
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import javax.crypto.spec.SecretKeySpec

/** Issues tokens ([TokenIssuer]) and builds the matching [JwtDecoder] for the security filter chain. */
@Component
class JwtTokenService(
    private val properties: SharedProperties,
    private val clock: Clock,
) : TokenIssuer {
    private val key: SecretKeySpec

    init {
        val secret = properties.auth.jwtSecret.toByteArray()
        require(secret.size >= MIN_SECRET_BYTES) {
            "microstock.auth.jwt-secret must be at least $MIN_SECRET_BYTES bytes (set MICROSTOCK_AUTH_JWT_SECRET)"
        }
        key = SecretKeySpec(secret, "HmacSHA256")
    }

    private val encoder = NimbusJwtEncoder.withSecretKey(key).build()

    override fun issue(user: AuthenticatedUser): IssuedToken {
        val now = Instant.now(clock)
        val expiresAt = now.plus(properties.auth.tokenTtl)
        val claims =
            JwtClaimsSet
                .builder()
                .issuer(properties.auth.issuer)
                .subject(user.userId.toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(CurrentUser.Claims.ROLES, user.roles.map { it.claimValue })
                .apply {
                    user.cityId?.let { claim(CurrentUser.Claims.CITY_ID, it.toString()) }
                    user.brandId?.let { claim(CurrentUser.Claims.BRAND_ID, it.toString()) }
                    user.stockistId?.let { claim(CurrentUser.Claims.STOCKIST_ID, it.toString()) }
                }.build()
        val header = JwsHeader.with(MacAlgorithm.HS256).build()
        return IssuedToken(encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue, expiresAt)
    }

    /** A decoder that checks the signature, expiry and issuer. */
    fun decoder(): JwtDecoder =
        NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build().apply {
            setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.auth.issuer))
        }

    private companion object {
        const val MIN_SECRET_BYTES = 32
    }
}
