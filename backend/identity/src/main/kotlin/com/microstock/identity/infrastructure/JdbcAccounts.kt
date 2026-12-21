// Database access for users, OTP challenges, sessions and staff users.
// Module: identity (module 1). Rules: IDN-01 (OTP storage), IDN-05 (staff have no passwords).

package com.microstock.identity.infrastructure

import com.microstock.identity.domain.OtpChallenge
import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** A phone-OTP user. */
data class UserRow(
    val id: UserId,
    val phone: PhoneNumber,
    val displayName: String?,
)

/** Users who sign in with a phone OTP. */
@Repository
class JdbcUsers(
    private val jdbc: JdbcClient,
) {
    /** The user with [phone], created on first sign-in. */
    fun findOrCreate(phone: PhoneNumber): UserRow {
        jdbc
            .sql("INSERT INTO users (id, phone) VALUES (:id, :phone) ON CONFLICT (phone) DO NOTHING")
            .param("id", UserId.new().value)
            .param("phone", phone.value)
            .update()
        return requireNotNull(findByPhone(phone))
    }

    /** The user with [phone], or null. */
    fun findByPhone(phone: PhoneNumber): UserRow? =
        jdbc
            .sql("SELECT id, phone, display_name FROM users WHERE phone = :phone")
            .param("phone", phone.value)
            .query { rs, _ -> UserRow(UserId(rs.getObject("id", UUID::class.java)), phone, rs.getString("display_name")) }
            .optional()
            .orElse(null)

    /** The user with [id], or null. */
    fun find(id: UserId): UserRow? =
        jdbc
            .sql("SELECT id, phone, display_name FROM users WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> UserRow(id, PhoneNumber.parse(rs.getString("phone")), rs.getString("display_name")) }
            .optional()
            .orElse(null)

    /** Sets the name shown for [id] if it has none yet. */
    fun nameIfMissing(
        id: UserId,
        name: String,
    ) {
        jdbc
            .sql("UPDATE users SET display_name = :name WHERE id = :id AND display_name IS NULL")
            .param("id", id.value)
            .param("name", name)
            .update()
    }
}

/** OTP challenges (IDN-01). */
@Repository
class JdbcOtpChallenges(
    private val jdbc: JdbcClient,
) {
    /** Stores a new challenge. */
    fun insert(challenge: OtpChallenge) {
        jdbc
            .sql(
                """
                INSERT INTO otp_challenges (id, phone, purpose, code_hash, expires_at)
                VALUES (:id, :phone, :purpose, :hash, :expiresAt)
                """.trimIndent(),
            ).param("id", challenge.id)
            .param("phone", challenge.phone.value)
            .param("purpose", challenge.purpose.name)
            .param("hash", challenge.codeHash)
            .param("expiresAt", Timestamp.from(challenge.expiresAt))
            .update()
    }

    /** IDN-01: how many codes [phone] asked for since [since], for the per-phone rate limit. */
    fun countSince(
        phone: PhoneNumber,
        since: Instant,
    ): Int =
        jdbc
            .sql("SELECT count(*) FROM otp_challenges WHERE phone = :phone AND created_at >= :since")
            .param("phone", phone.value)
            .param("since", Timestamp.from(since))
            .query(Int::class.java)
            .single()

    /** Loads a challenge and locks it, so two verify calls can't both use the same attempt. */
    fun findForUpdate(id: UUID): OtpChallenge? =
        jdbc
            .sql("SELECT * FROM otp_challenges WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query { rs, _ ->
                OtpChallenge(
                    id = id,
                    phone = PhoneNumber.parse(rs.getString("phone")),
                    purpose = OtpPurpose.valueOf(rs.getString("purpose")),
                    codeHash = rs.getString("code_hash"),
                    expiresAt = rs.getTimestamp("expires_at").toInstant(),
                    attempts = rs.getInt("attempts"),
                    verifiedAt = rs.getTimestamp("verified_at")?.toInstant(),
                )
            }.optional()
            .orElse(null)

    /** Counts one attempt and, when [verifiedAt] is set, marks the code as used. */
    fun recordAttempt(
        id: UUID,
        verifiedAt: Instant?,
    ) {
        jdbc
            .sql("UPDATE otp_challenges SET attempts = attempts + 1, verified_at = :verifiedAt WHERE id = :id")
            .param("id", id)
            .param("verifiedAt", verifiedAt?.let(Timestamp::from))
            .update()
    }
}

/** A record of one issued token. */
data class SessionRecord(
    val subjectId: UUID,
    val kind: String,
    val roles: List<String>,
    val cityId: CityId?,
    val brandId: BrandId?,
    val stockistId: StockistId?,
    val issuedAt: Instant,
    val expiresAt: Instant,
)

/** Issued tokens, kept for audit (tokens are stateless, see ADR 0005). */
@Repository
class JdbcSessions(
    private val jdbc: JdbcClient,
) {
    /** Records an issued token. */
    fun record(session: SessionRecord) {
        jdbc
            .sql(
                """
                INSERT INTO sessions (id, city_id, subject_id, kind, roles, brand_id, stockist_id, issued_at, expires_at)
                VALUES (:id, :cityId, :subject, :kind, :roles, :brandId, :stockistId, :issuedAt, :expiresAt)
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", session.cityId?.value)
            .param("subject", session.subjectId)
            .param("kind", session.kind)
            .param("roles", session.roles.toTypedArray())
            .param("brandId", session.brandId?.value)
            .param("stockistId", session.stockistId?.value)
            .param("issuedAt", Timestamp.from(session.issuedAt))
            .param("expiresAt", Timestamp.from(session.expiresAt))
            .update()
    }
}

/** A member of the operations team. */
data class StaffRow(
    val id: UserId,
    val cityId: CityId?,
    val email: String,
    val displayName: String,
    val roles: List<String>,
    val active: Boolean,
)

/** Staff users (IDN-05: single sign-on only; the table has no password column). */
@Repository
class JdbcStaffUsers(
    private val jdbc: JdbcClient,
) {
    /** The staff member with [email] (case-insensitive), or null. */
    fun findByEmail(email: String): StaffRow? =
        jdbc
            .sql("SELECT * FROM staff_users WHERE lower(email) = lower(:email)")
            .param("email", email)
            .query { rs, _ -> staffRow(rs) }
            .optional()
            .orElse(null)

    /** Active staff with the ops or admin role for [cityId], or for every city when null, by name. */
    fun activeOps(cityId: CityId?): List<StaffRow> =
        jdbc
            .sql(
                """
                SELECT * FROM staff_users
                WHERE active AND roles && ARRAY['ops', 'admin']::text[] AND (city_id IS NULL OR CAST(:cityId AS uuid) IS NULL OR city_id = :cityId)
                ORDER BY display_name
                """.trimIndent(),
            ).param("cityId", cityId?.value)
            .query { rs, _ -> staffRow(rs) }
            .list()

    private fun staffRow(rs: java.sql.ResultSet) =
        StaffRow(
            id = UserId(rs.getObject("id", UUID::class.java)),
            cityId = rs.getObject("city_id", UUID::class.java)?.let(::CityId),
            email = rs.getString("email"),
            displayName = rs.getString("display_name"),
            roles = (rs.getArray("roles").array as Array<*>).map { it.toString() },
            active = rs.getBoolean("active"),
        )

    /** Remembers which provider account signed in, and when. */
    fun recordSignIn(
        id: UserId,
        provider: String,
        subject: String,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE staff_users SET sso_provider = :provider, sso_subject = :subject, last_sign_in_at = :at
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("provider", provider)
            .param("subject", subject)
            .param("at", Timestamp.from(at))
            .update()
    }
}
