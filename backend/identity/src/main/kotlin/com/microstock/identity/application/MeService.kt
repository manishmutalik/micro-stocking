// GET /me: who the caller is, their roles and permissions. Module: identity (module 1).

package com.microstock.identity.application

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service

/**
 * The signed-in caller.
 *
 * @property displayName the person's name, if known
 * @property phone for phone users; null for staff
 * @property email for staff; null for phone users
 * @property permissions union of the permissions of every role (from the `roles` table)
 */
data class MeView(
    val userId: UserId,
    val roles: List<String>,
    val permissions: List<String>,
    val cityId: CityId?,
    val brandId: BrandId?,
    val stockistId: StockistId?,
    val displayName: String?,
    val phone: String?,
    val email: String?,
)

/** Builds [MeView]. */
@Service
class MeService(
    private val jdbc: JdbcClient,
) {
    /** Profile, roles and permissions of [caller]. */
    fun me(caller: AuthenticatedUser): MeView {
        val roleCodes = caller.roles.map { it.claimValue }.sorted()
        val permissions =
            if (roleCodes.isEmpty()) {
                emptyList()
            } else {
                jdbc
                    .sql("SELECT DISTINCT unnest(permissions) FROM roles WHERE code IN (:codes) ORDER BY 1")
                    .param("codes", roleCodes)
                    .query { rs, _ -> rs.getString(1) }
                    .list()
            }
        val phoneUser =
            jdbc
                .sql("SELECT display_name, phone FROM users WHERE id = :id")
                .param("id", caller.userId.value)
                .query { rs, _ -> rs.getString("display_name") to rs.getString("phone") }
                .optional()
                .orElse(null)
        val staff =
            jdbc
                .sql("SELECT display_name, email FROM staff_users WHERE id = :id")
                .param("id", caller.userId.value)
                .query { rs, _ -> rs.getString("display_name") to rs.getString("email") }
                .optional()
                .orElse(null)
        return MeView(
            userId = caller.userId,
            roles = roleCodes,
            permissions = permissions,
            cityId = caller.cityId,
            brandId = caller.brandId,
            stockistId = caller.stockistId,
            displayName = phoneUser?.first ?: staff?.first,
            phone = phoneUser?.second,
            email = staff?.second,
        )
    }
}
