// Who is making the current request, read from the JWT. Module: shared (module 0). Rule: IDN-03.

package com.microstock.shared.api.auth

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId

/**
 * The signed-in caller.
 *
 * IDN-03: [brandId] and [stockistId] are the scope used by row-level filters: a brand user only
 * sees their brand's rows and a stockist only their own.
 *
 * @property userId the user's ID (JWT `sub`)
 * @property roles roles granted by the token
 * @property cityId the home city, if the token carries one
 * @property brandId the brand a `brand_user` belongs to
 * @property stockistId the stockist profile of a `stockist`
 */
data class AuthenticatedUser(
    val userId: UserId,
    val roles: Set<Role>,
    val cityId: CityId? = null,
    val brandId: BrandId? = null,
    val stockistId: StockistId? = null,
) {
    /** True if the user has [role]; admins also count as ops (OPS-02). */
    fun hasRole(role: Role): Boolean = role in roles || (role == Role.OPS && Role.ADMIN in roles)

    /**
     * IDN-03: whether this user may see or change brand [brand]'s data. Ops and admins may (they
     * run approvals); a brand user only for the brand in their token. Everyone else may not.
     */
    fun canAccessBrand(brand: BrandId): Boolean = hasRole(Role.OPS) || (Role.BRAND_USER in roles && brandId == brand)

    /**
     * IDN-03: whether this user may see stockist [stockist]'s data. Ops and admins may; a stockist
     * only their own profile.
     */
    fun canAccessStockist(stockist: StockistId): Boolean = hasRole(Role.OPS) || (Role.STOCKIST in roles && stockistId == stockist)

    /** Text used in audit entries, e.g. `user:0190…(admin)`. */
    fun auditLabel(): String = "user:$userId(${roles.joinToString(",") { it.claimValue }})"
}
