// Builds the JWT for a signed-in person from what the database says they are.
// Module: identity (module 1). Rules: IDN-02, IDN-03 (scope claims drive row-level filters).

package com.microstock.identity.application

import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.infrastructure.JdbcBrandUsers
import com.microstock.identity.infrastructure.JdbcSessions
import com.microstock.identity.infrastructure.JdbcStockists
import com.microstock.identity.infrastructure.SessionRecord
import com.microstock.identity.infrastructure.UserRow
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.IssuedToken
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.auth.TokenIssuer
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

/**
 * The result of a sign-in or token refresh.
 *
 * @property token the bearer token to send as `Authorization: Bearer …`
 * @property user what the token says: roles and brand/stockist scope
 */
data class SignInResult(
    val token: String,
    val expiresAt: Instant,
    val user: AuthenticatedUser,
)

/** Issues tokens and records each one in `sessions`. */
@Service
class SessionTokens(
    private val tokens: TokenIssuer,
    private val sessions: JdbcSessions,
    private val brandUsers: JdbcBrandUsers,
    private val stockists: JdbcStockists,
    private val clock: Clock,
) {
    /**
     * A token for a phone user signing in as [purpose].
     *
     * IDN-03: the brand or stockist ID put in the token is looked up from the database, never taken
     * from the request, so a user can only ever be scoped to their own brand or stockist profile.
     * A user with no brand yet (signing up) or no profile yet (applying) gets the role without a scope.
     */
    fun forPhoneUser(
        user: UserRow,
        purpose: OtpPurpose,
        kind: String,
    ): SignInResult {
        val principal =
            when (purpose) {
                OtpPurpose.CUSTOMER -> AuthenticatedUser(user.id, setOf(Role.CUSTOMER))
                OtpPurpose.BRAND -> brandUser(user)
                OtpPurpose.STOCKIST -> stockist(user)
            }
        return issue(principal, kind)
    }

    /** A token for [principal] (staff after SSO, or a refreshed phone user). */
    fun issue(
        principal: AuthenticatedUser,
        kind: String,
    ): SignInResult {
        val issued: IssuedToken = tokens.issue(principal)
        sessions.record(
            SessionRecord(
                subjectId = principal.userId.value,
                kind = kind,
                roles = principal.roles.map { it.claimValue },
                cityId = principal.cityId,
                brandId = principal.brandId,
                stockistId = principal.stockistId,
                issuedAt = Instant.now(clock),
                expiresAt = issued.expiresAt,
            ),
        )
        return SignInResult(issued.token, issued.expiresAt, principal)
    }

    private fun brandUser(user: UserRow): AuthenticatedUser {
        val membership = brandUsers.findLiveByPhone(user.phone)
        if (membership != null && membership.status == "INVITED") brandUsers.activate(membership.id, user.id)
        return AuthenticatedUser(user.id, setOf(Role.BRAND_USER), membership?.cityId, membership?.brandId)
    }

    private fun stockist(user: UserRow): AuthenticatedUser {
        val profile = stockists.findByPhone(user.phone)
        if (profile != null && profile.userId == null) stockists.linkUser(profile.id, user.id)
        // Every applicant (even a rejected one) is scoped to their own profile so they can see its
        // status. Being in the token never makes a stockist assignable: IDN-02 checks the status.
        return AuthenticatedUser(user.id, setOf(Role.STOCKIST), profile?.cityId, stockistId = profile?.id)
    }
}
