// Database access for Storefront page settings and brand theme versions.
// Module: catalogue (module 2). Rules: CAT-04, CAT-06.

package com.microstock.catalogue.infrastructure

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.util.UUID

/** One brand's Storefront settings row. */
data class StorefrontRow(
    val brandId: BrandId,
    val cityId: CityId,
    val logoKey: String?,
    val bannerKey: String?,
    val story: String?,
    val deliveryFeePolicy: String,
    val absorbAbovePaise: Long?,
    val packingLabelNote: String?,
    val themeVersion: Int?,
)

/** One saved theme version (CAT-06). */
data class ThemeRow(
    val version: Int,
    val primaryHex: String,
    val accentHex: String?,
    val font: String,
    val tokens: Map<String, String>,
    val fellBackToDefault: Boolean,
    val notes: List<String>,
)

/** Storefront settings and themes. */
@Repository
class JdbcStorefront(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /** The settings of [brandId], or null if never saved. */
    fun find(brandId: BrandId): StorefrontRow? =
        jdbc
            .sql("SELECT * FROM storefront_settings WHERE brand_id = :id")
            .param("id", brandId.value)
            .query { rs, _ ->
                StorefrontRow(
                    brandId = brandId,
                    cityId = CityId(rs.getObject("city_id", UUID::class.java)),
                    logoKey = rs.getString("logo_key"),
                    bannerKey = rs.getString("banner_key"),
                    story = rs.getString("story"),
                    deliveryFeePolicy = rs.getString("delivery_fee_policy"),
                    absorbAbovePaise = rs.getLong("absorb_above_paise").takeUnless { rs.wasNull() },
                    packingLabelNote = rs.getString("packing_label_note"),
                    themeVersion = rs.getInt("theme_version").takeUnless { rs.wasNull() },
                )
            }.optional()
            .orElse(null)

    /** Inserts or replaces the settings row. */
    fun save(row: StorefrontRow) {
        jdbc
            .sql(
                """
                INSERT INTO storefront_settings (brand_id, city_id, logo_key, banner_key, story, delivery_fee_policy,
                                                 absorb_above_paise, packing_label_note, theme_version)
                VALUES (:brandId, :cityId, :logo, :banner, :story, :policy, :threshold, :label, :themeVersion)
                ON CONFLICT (brand_id) DO UPDATE SET logo_key = excluded.logo_key, banner_key = excluded.banner_key,
                    story = excluded.story, delivery_fee_policy = excluded.delivery_fee_policy,
                    absorb_above_paise = excluded.absorb_above_paise, packing_label_note = excluded.packing_label_note,
                    theme_version = excluded.theme_version, updated_at = now()
                """.trimIndent(),
            ).param("brandId", row.brandId.value)
            .param("cityId", row.cityId.value)
            .param("logo", row.logoKey)
            .param("banner", row.bannerKey)
            .param("story", row.story)
            .param("policy", row.deliveryFeePolicy)
            .param("threshold", row.absorbAbovePaise)
            .param("label", row.packingLabelNote)
            .param("themeVersion", row.themeVersion)
            .update()
    }

    /** Saves a new theme version and returns its number (1, 2, 3, ...). */
    fun addTheme(
        brandId: BrandId,
        cityId: CityId,
        theme: ThemeRow,
    ): Int {
        val version =
            jdbc
                .sql("SELECT COALESCE(max(version), 0) + 1 FROM brand_themes WHERE brand_id = :id")
                .param("id", brandId.value)
                .query(Int::class.java)
                .single()
        jdbc
            .sql(
                """
                INSERT INTO brand_themes (id, city_id, brand_id, version, primary_hex, accent_hex, font, tokens,
                                          fell_back_to_default, notes)
                VALUES (:id, :cityId, :brandId, :version, :primary, :accent, :font, CAST(:tokens AS jsonb), :fellBack, :notes)
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", cityId.value)
            .param("brandId", brandId.value)
            .param("version", version)
            .param("primary", theme.primaryHex)
            .param("accent", theme.accentHex)
            .param("font", theme.font)
            .param("tokens", objectMapper.writeValueAsString(theme.tokens))
            .param("fellBack", theme.fellBackToDefault)
            .param("notes", theme.notes.toTypedArray())
            .update()
        return version
    }

    /** Theme [version] of [brandId], or null. */
    fun theme(
        brandId: BrandId,
        version: Int,
    ): ThemeRow? =
        jdbc
            .sql("SELECT * FROM brand_themes WHERE brand_id = :id AND version = :version")
            .param("id", brandId.value)
            .param("version", version)
            .query { rs, _ ->
                @Suppress("UNCHECKED_CAST")
                ThemeRow(
                    version = version,
                    primaryHex = rs.getString("primary_hex"),
                    accentHex = rs.getString("accent_hex"),
                    font = rs.getString("font"),
                    tokens = objectMapper.readValue(rs.getString("tokens"), Map::class.java) as Map<String, String>,
                    fellBackToDefault = rs.getBoolean("fell_back_to_default"),
                    notes = (rs.getArray("notes").array as Array<*>).map { it.toString() },
                )
            }.optional()
            .orElse(null)
}
