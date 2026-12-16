// Issues signed JWTs for a user. Module: shared (module 0). Used by identity (OTP login, SSO).

package com.microstock.shared.api.auth

import java.time.Instant

/** Creates signed access tokens. Identity calls this after a successful OTP or SSO login. */
interface TokenIssuer {
    /**
     * Issues a token for [user].
     *
     * @return the signed token and when it expires
     */
    fun issue(user: AuthenticatedUser): IssuedToken
}

/** A signed JWT and its expiry time. */
data class IssuedToken(
    val token: String,
    val expiresAt: Instant,
)
