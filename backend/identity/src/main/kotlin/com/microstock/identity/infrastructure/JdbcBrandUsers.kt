// Database access for brand team members. Module: identity (module 1). Rules: IDN-03.

package com.microstock.identity.infrastructure

import com.microstock.identity.domain.PhoneNumber
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.UserId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

/** One member of a brand's team. */
data class BrandUserRow(
    val id: UUID,
    val cityId: CityId,
    val brandId: BrandId,
    val userId: UserId?,
    val phone: PhoneNumber,
    val displayName: String,
    val email: String?,
    val brandRole: String,
    val status: String,
)

/** Brand users. Every query is filtered by brand or by the member's own phone (IDN-03). */
@Repository
class JdbcBrandUsers(
    private val jdbc: JdbcClient,
) {
    /** The live (invited or active) membership of [phone], or null. A phone belongs to one brand at most. */
    fun findLiveByPhone(phone: PhoneNumber): BrandUserRow? =
        jdbc
            .sql("SELECT * FROM brand_users WHERE phone = :phone AND status <> 'REMOVED'")
            .param("phone", phone.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** Team members of [brandId] (IDN-03: only that brand's rows). */
    fun listForBrand(brandId: BrandId): List<BrandUserRow> =
        jdbc
            .sql("SELECT * FROM brand_users WHERE brand_id = :brandId AND status <> 'REMOVED' ORDER BY created_at")
            .param("brandId", brandId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** Adds a member. */
    fun insert(
        row: BrandUserRow,
        invitedBy: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO brand_users (id, city_id, brand_id, user_id, phone, display_name, email, brand_role, status, invited_by)
                VALUES (:id, :cityId, :brandId, :userId, :phone, :name, :email, :role, :status, :invitedBy)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("brandId", row.brandId.value)
            .param("userId", row.userId?.value)
            .param("phone", row.phone.value)
            .param("name", row.displayName)
            .param("email", row.email)
            .param("role", row.brandRole)
            .param("status", row.status)
            .param("invitedBy", invitedBy)
            .update()
    }

    /** Links an invited member to the user who just signed in with the invited phone, and activates them. */
    fun activate(
        id: UUID,
        userId: UserId,
    ) {
        jdbc
            .sql("UPDATE brand_users SET user_id = :userId, status = 'ACTIVE' WHERE id = :id")
            .param("id", id)
            .param("userId", userId.value)
            .update()
    }

    private fun row(rs: ResultSet) =
        BrandUserRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            userId = rs.getObject("user_id", UUID::class.java)?.let(::UserId),
            phone = PhoneNumber.parse(rs.getString("phone")),
            displayName = rs.getString("display_name"),
            email = rs.getString("email"),
            brandRole = rs.getString("brand_role"),
            status = rs.getString("status"),
        )
}
