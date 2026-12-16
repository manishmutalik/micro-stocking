// Unit tests for staff single sign-on token checks. Module: identity (module 1). Rules: IDN-05.

package com.microstock.identity

import com.microstock.identity.application.SsoProvider
import com.microstock.identity.infrastructure.OidcStaffIdentityVerifier
import com.microstock.shared.api.errors.DomainException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Date

class OidcStaffIdentityVerifierTest {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val google = IdentityProperties.Google(clientId = "ops-console", hostedDomains = listOf("microstock.example"))
    private val properties = IdentityProperties(sso = IdentityProperties.Sso(google = google))

    private val verifier =
        OidcStaffIdentityVerifier(
            properties,
            mapOf(
                SsoProvider.GOOGLE to
                    lazy {
                        NimbusJwtDecoder.withPublicKey(keys.public as RSAPublicKey).build().apply {
                            setJwtValidator(OidcStaffIdentityVerifier.googleValidator(google))
                        }
                    },
            ),
        )

    private fun token(
        audience: String = "ops-console",
        hd: String = "microstock.example",
        issuer: String = "https://accounts.google.com",
        emailVerified: Boolean = true,
        expires: Instant = Instant.now().plusSeconds(300),
    ): String {
        val claims =
            JWTClaimsSet
                .Builder()
                .issuer(issuer)
                .subject("google-123")
                .audience(audience)
                .claim("hd", hd)
                .claim("email", "ops@microstock.example")
                .claim("email_verified", emailVerified)
                .issueTime(Date())
                .expirationTime(Date.from(expires))
                .build()
        return SignedJWT(JWSHeader(JWSAlgorithm.RS256), claims).apply { sign(RSASSASigner(keys.private)) }.serialize()
    }

    @Test
    fun `a valid Google Workspace ID token gives the verified work email (IDN-05)`() {
        val identity = verifier.verify(SsoProvider.GOOGLE, token())
        assertThat(identity.email).isEqualTo("ops@microstock.example")
        assertThat(identity.subject).isEqualTo("google-123")
    }

    @Test
    fun `tokens for another app, another Workspace domain, another issuer, expired or unverified are refused (IDN-05)`() {
        listOf(
            token(audience = "someone-else"),
            token(hd = "gmail.com"),
            token(issuer = "https://evil.example"),
            token(expires = Instant.now().minusSeconds(600)),
            token(emailVerified = false),
            "not-a-token",
        ).forEach { bad ->
            assertThatThrownBy { verifier.verify(SsoProvider.GOOGLE, bad) }.isInstanceOf(DomainException::class.java)
        }
    }

    @Test
    fun `an unconfigured provider and dev tokens outside local development are refused (IDN-05)`() {
        assertThatThrownBy { verifier.verify(SsoProvider.MICROSOFT, token()) }.isInstanceOf(DomainException::class.java)
        assertThatThrownBy { verifier.verify(SsoProvider.DEV, "dev:ops@microstock.example") }.isInstanceOf(DomainException::class.java)
    }
}
