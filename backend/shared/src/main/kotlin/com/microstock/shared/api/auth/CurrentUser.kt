// Reads the signed-in caller from Spring Security. Module: shared (module 0). Rule: IDN-03.

package com.microstock.shared.api.auth

import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt

/** Access to the user of the current request. */
object CurrentUser {
    /** JWT claim names used by [com.microstock.shared.infrastructure.auth.JwtTokenService]. */
    object Claims {
        const val ROLES = "roles"
        const val CITY_ID = "city_id"
        const val BRAND_ID = "brand_id"
        const val STOCKIST_ID = "stockist_id"
    }

    /** The caller, or null on a public endpoint. */
    fun orNull(): AuthenticatedUser? {
        val jwt = SecurityContextHolder.getContext().authentication?.principal as? Jwt ?: return null
        return fromJwt(jwt)
    }

    /** The caller. @throws DomainException with UNAUTHENTICATED if nobody is signed in. */
    fun require(): AuthenticatedUser = orNull() ?: throw DomainException(ErrorCode.UNAUTHENTICATED, "Please sign in to continue.")

    /** Builds an [AuthenticatedUser] from a verified token. Unknown roles are ignored. */
    fun fromJwt(jwt: Jwt): AuthenticatedUser =
        AuthenticatedUser(
            userId = UserId.parse(requireNotNull(jwt.subject) { "Token has no subject" }),
            roles =
                jwt
                    .getClaimAsStringList(Claims.ROLES)
                    .orEmpty()
                    .mapNotNull(Role::fromClaim)
                    .toSet(),
            cityId = jwt.getClaimAsString(Claims.CITY_ID)?.let(CityId::parse),
            brandId = jwt.getClaimAsString(Claims.BRAND_ID)?.let(BrandId::parse),
            stockistId = jwt.getClaimAsString(Claims.STOCKIST_ID)?.let(StockistId::parse),
        )
}
