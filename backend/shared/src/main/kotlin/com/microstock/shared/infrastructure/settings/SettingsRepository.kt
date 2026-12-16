// Database access for the `settings` table. Module: shared (module 0).

package com.microstock.shared.infrastructure.settings

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

/** One row of the `settings` table. */
data class SettingRow(
    val key: String,
    val cityId: UUID?,
    val value: String?,
    val updatedAt: Instant,
    val updatedBy: String,
)

/** Reads and writes rows of the `settings` table. Only the settings service uses it. */
@Repository
class SettingsRepository(
    private val jdbc: JdbcClient,
) {
    /** All rows for [key]: the global row and any city overrides. */
    fun findByKey(key: String): List<SettingRow> =
        jdbc
            .sql("SELECT key, city_id, value, updated_at, updated_by FROM settings WHERE key = :key")
            .param("key", key)
            .query(::mapRow)
            .list()

    /** Every row, for the ops console list. */
    fun findAll(): List<SettingRow> =
        jdbc
            .sql("SELECT key, city_id, value, updated_at, updated_by FROM settings ORDER BY key, city_id NULLS FIRST")
            .query(::mapRow)
            .list()

    /** Locks and returns the row for [key] and [cityId] so concurrent edits are serialised. */
    fun findForUpdate(
        key: String,
        cityId: UUID?,
    ): SettingRow? =
        jdbc
            .sql(
                """
                SELECT key, city_id, value, updated_at, updated_by FROM settings
                WHERE key = :key AND city_id IS NOT DISTINCT FROM :cityId FOR UPDATE
                """.trimIndent(),
            ).param("key", key)
            .param("cityId", cityId)
            .query(::mapRow)
            .optional()
            .orElse(null)

    /** Inserts or replaces the value for [key] and [cityId]. */
    fun upsert(
        key: String,
        cityId: UUID?,
        value: String?,
        updatedBy: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO settings (key, city_id, value, updated_at, updated_by)
                VALUES (:key, :cityId, :value, now(), :updatedBy)
                ON CONFLICT ON CONSTRAINT settings_key_city_unique
                DO UPDATE SET value = EXCLUDED.value, updated_at = now(), updated_by = EXCLUDED.updated_by
                """.trimIndent(),
            ).param("key", key)
            .param("cityId", cityId)
            .param("value", value)
            .param("updatedBy", updatedBy)
            .update()
    }

    /** Removes a city override so the global value applies again. */
    fun deleteCityOverride(
        key: String,
        cityId: UUID,
    ) {
        jdbc
            .sql("DELETE FROM settings WHERE key = :key AND city_id = :cityId")
            .param("key", key)
            .param("cityId", cityId)
            .update()
    }

    private fun mapRow(
        rs: java.sql.ResultSet,
        @Suppress("UNUSED_PARAMETER") rowNum: Int,
    ) = SettingRow(
        key = rs.getString("key"),
        cityId = rs.getObject("city_id", UUID::class.java),
        value = rs.getString("value"),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
        updatedBy = rs.getString("updated_by"),
    )
}
