// Shops, connection codes, city locations, variants and the variant→SKU map.
// Module: integration-shopify (module 9). Rules: SHP-02 (a shop belongs to one brand), SHP-05.

package com.microstock.shopify.infrastructure

import com.microstock.shared.api.crypto.EncryptedDocument
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shopify.application.RemoteVariant
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** Connection status. SHP-05: `INACTIVE` after uninstall; nothing syncs. */
enum class ShopStatus { PENDING_LINK, ACTIVE, INACTIVE }

/**
 * One installed store.
 *
 * @property token the encrypted offline access token, or null once uninstalled
 * @property sameDayRatePaise the brand's price for same-day delivery at checkout; null = the network's fee
 */
data class ShopRow(
    val id: UUID,
    val cityId: CityId?,
    val shopDomain: String,
    val brandId: BrandId?,
    val status: ShopStatus,
    val token: EncryptedDocument?,
    val scopes: String,
    val shopName: String?,
    val offerSameDay: Boolean,
    val offerExpress: Boolean,
    val sameDayRatePaise: Long?,
    val expressRatePaise: Long?,
    val carrierServiceId: String?,
    val installedAt: Instant,
    val linkedAt: Instant?,
    val uninstalledAt: Instant?,
    /** When the access token stops working (null = an old non-expiring token). */
    val tokenExpiresAt: Instant? = null,
    val refreshToken: EncryptedDocument? = null,
    val refreshExpiresAt: Instant? = null,
)

/** A store's access token and the refresh token that renews it, encrypted. */
data class StoredToken(
    val token: EncryptedDocument,
    val expiresAt: Instant?,
    val refreshToken: EncryptedDocument?,
    val refreshExpiresAt: Instant?,
)

/** A connection code. */
data class LinkCodeRow(
    val code: String,
    val cityId: CityId,
    val brandId: BrandId,
    val expiresAt: Instant,
    val usedAt: Instant?,
)

/** The Shopify location holding a city's stock. */
data class LocationRow(
    val cityId: CityId,
    val locationGid: String,
    val locationName: String,
)

/** A variant with its mapping, if any. */
data class VariantRow(
    val variantGid: String,
    val productTitle: String,
    val variantTitle: String?,
    val sku: String?,
    val barcode: String?,
    val inventoryItemGid: String?,
    val pricePaise: Long?,
    val skuId: SkuId?,
    val matchedBy: String?,
)

/** The shop tables. */
@Repository
@Suppress("TooManyFunctions") // one repository for the shop aggregate and its child tables
class JdbcShops(
    private val jdbc: JdbcClient,
) {
    /** The shop with [domain], locked when [lock], or null. */
    fun findByDomain(
        domain: String,
        lock: Boolean = false,
    ): ShopRow? =
        jdbc
            .sql("SELECT * FROM shopify_shops WHERE shop_domain = :domain" + if (lock) " FOR UPDATE" else "")
            .param("domain", domain)
            .query { rs, _ -> shop(rs) }
            .optional()
            .orElse(null)

    /** One shop, or null. */
    fun find(
        id: UUID,
        lock: Boolean = false,
    ): ShopRow? =
        jdbc
            .sql("SELECT * FROM shopify_shops WHERE id = :id" + if (lock) " FOR UPDATE" else "")
            .param("id", id)
            .query { rs, _ -> shop(rs) }
            .optional()
            .orElse(null)

    /** The brand's connected shop, or its most recent one, or null. */
    fun latestForBrand(brandId: BrandId): ShopRow? =
        jdbc
            .sql(
                "SELECT * FROM shopify_shops WHERE brand_id = :brand " +
                    "ORDER BY (status = 'ACTIVE') DESC, coalesce(linked_at, installed_at) DESC LIMIT 1",
            ).param("brand", brandId.value)
            .query { rs, _ -> shop(rs) }
            .optional()
            .orElse(null)

    /** Active shops of a brand (at most one). */
    fun activeForBrand(brandId: BrandId): ShopRow? =
        jdbc
            .sql("SELECT * FROM shopify_shops WHERE brand_id = :brand AND status = 'ACTIVE'")
            .param("brand", brandId.value)
            .query { rs, _ -> shop(rs) }
            .optional()
            .orElse(null)

    /** Records an install (or a reinstall, which replaces the token and keeps the shop's settings). */
    fun saveInstall(
        domain: String,
        token: StoredToken,
        scopes: String,
        status: ShopStatus,
    ): UUID {
        jdbc
            .sql(
                """
                INSERT INTO shopify_shops (id, shop_domain, status, token_ciphertext, token_iv, token_key_version, scopes)
                VALUES (:id, :domain, :status, :ct, :iv, :kv, :scopes)
                ON CONFLICT (shop_domain) DO UPDATE SET status = excluded.status, token_ciphertext = excluded.token_ciphertext,
                    token_iv = excluded.token_iv, token_key_version = excluded.token_key_version, scopes = excluded.scopes,
                    installed_at = now(), uninstalled_at = NULL, updated_at = now()
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("domain", domain)
            .param("status", status.name)
            .param("ct", token.token.ciphertext)
            .param("iv", token.token.iv)
            .param("kv", token.token.keyVersion)
            .param("scopes", scopes)
            .update()
        val id = requireNotNull(findByDomain(domain)).id
        saveToken(id, token)
        return id
    }

    /** Stores a renewed access token (and the new refresh token: Shopify rotates it on every renewal). */
    fun saveToken(
        id: UUID,
        token: StoredToken,
    ) {
        jdbc
            .sql(
                """
                UPDATE shopify_shops SET token_ciphertext = :ct, token_iv = :iv, token_key_version = :kv,
                    token_expires_at = :expires, refresh_ciphertext = :rct, refresh_iv = :riv, refresh_key_version = :rkv,
                    refresh_expires_at = :rexpires, updated_at = now()
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("ct", token.token.ciphertext)
            .param("iv", token.token.iv)
            .param("kv", token.token.keyVersion)
            .param("expires", token.expiresAt?.let(Timestamp::from))
            .param("rct", token.refreshToken?.ciphertext)
            .param("riv", token.refreshToken?.iv)
            .param("rkv", token.refreshToken?.keyVersion)
            .param("rexpires", token.refreshExpiresAt?.let(Timestamp::from))
            .update()
    }

    /** Ties a shop to a brand and makes it active. */
    fun link(
        id: UUID,
        brandId: BrandId,
        cityId: CityId,
    ) {
        jdbc
            .sql(
                "UPDATE shopify_shops SET brand_id = :brand, city_id = :city, status = 'ACTIVE', linked_at = now(), " +
                    "updated_at = now() WHERE id = :id",
            ).param("id", id)
            .param("brand", brandId.value)
            .param("city", cityId.value)
            .update()
    }

    /** Changes a shop's status. */
    fun setStatus(
        id: UUID,
        status: ShopStatus,
    ) {
        jdbc
            .sql("UPDATE shopify_shops SET status = :status, updated_at = now() WHERE id = :id")
            .param("id", id)
            .param("status", status.name)
            .update()
    }

    /** SHP-05: the app was removed; the token is wiped and the shop stops syncing. The brand link is kept. */
    fun markUninstalled(id: UUID) {
        jdbc
            .sql(
                """
                UPDATE shopify_shops SET status = 'INACTIVE', token_ciphertext = NULL, token_iv = NULL, token_key_version = NULL,
                    token_expires_at = NULL, refresh_ciphertext = NULL, refresh_iv = NULL, refresh_key_version = NULL,
                    refresh_expires_at = NULL, carrier_service_id = NULL, uninstalled_at = now(), updated_at = now() WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .update()
    }

    /** Stores the store's display name. */
    fun setShopName(
        id: UUID,
        name: String,
    ) {
        jdbc
            .sql("UPDATE shopify_shops SET shop_name = :name, updated_at = now() WHERE id = :id")
            .param("id", id)
            .param("name", name)
            .update()
    }

    /** Stores the delivery-rate callback's carrier service ID. */
    fun setCarrierService(
        id: UUID,
        carrierServiceId: String,
    ) {
        jdbc
            .sql("UPDATE shopify_shops SET carrier_service_id = :cs, updated_at = now() WHERE id = :id")
            .param("id", id)
            .param("cs", carrierServiceId)
            .update()
    }

    /** Saves the delivery options offered at the shop's checkout (flow 6). */
    fun setDeliveryOptions(
        id: UUID,
        offerSameDay: Boolean,
        offerExpress: Boolean,
        sameDayRatePaise: Long?,
        expressRatePaise: Long?,
    ) {
        jdbc
            .sql(
                """
                UPDATE shopify_shops SET offer_same_day = :sd, offer_express = :ex, same_day_rate_paise = :sdRate,
                    express_rate_paise = :exRate, updated_at = now() WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("sd", offerSameDay)
            .param("ex", offerExpress)
            .param("sdRate", sameDayRatePaise)
            .param("exRate", expressRatePaise)
            .update()
    }

    /** Saves a new connection code. */
    fun insertLinkCode(
        code: String,
        brandId: BrandId,
        cityId: CityId,
        createdBy: String,
        expiresAt: Instant,
    ) {
        jdbc
            .sql(
                "INSERT INTO shopify_link_codes (code, city_id, brand_id, created_by, expires_at) " +
                    "VALUES (:code, :city, :brand, :by, :expires)",
            ).param("code", code)
            .param("city", cityId.value)
            .param("brand", brandId.value)
            .param("by", createdBy)
            .param("expires", Timestamp.from(expiresAt))
            .update()
    }

    /** A connection code, locked, or null. */
    fun findLinkCode(code: String): LinkCodeRow? =
        jdbc
            .sql("SELECT * FROM shopify_link_codes WHERE code = :code FOR UPDATE")
            .param("code", code)
            .query { rs, _ ->
                LinkCodeRow(
                    rs.getString("code"),
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    BrandId(rs.getObject("brand_id", UUID::class.java)),
                    rs.getTimestamp("expires_at").toInstant(),
                    rs.getTimestamp("used_at")?.toInstant(),
                )
            }.optional()
            .orElse(null)

    /** Marks a code used by [shopId]. */
    fun useLinkCode(
        code: String,
        shopId: UUID,
    ) {
        jdbc
            .sql("UPDATE shopify_link_codes SET used_at = now(), shop_id = :shop WHERE code = :code")
            .param("code", code)
            .param("shop", shopId)
            .update()
    }

    /** The shop's city locations. */
    fun locations(shopId: UUID): List<LocationRow> =
        jdbc
            .sql("SELECT * FROM shopify_locations WHERE shop_id = :shop ORDER BY location_name")
            .param("shop", shopId)
            .query { rs, _ ->
                LocationRow(CityId(rs.getObject("city_id", UUID::class.java)), rs.getString("location_gid"), rs.getString("location_name"))
            }.list()

    /** Sets which Shopify location holds [cityId]'s stock. */
    fun setLocation(
        shopId: UUID,
        cityId: CityId,
        locationGid: String,
        locationName: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO shopify_locations (shop_id, city_id, location_gid, location_name) VALUES (:shop, :city, :gid, :name)
                ON CONFLICT (shop_id, city_id) DO UPDATE SET location_gid = excluded.location_gid,
                    location_name = excluded.location_name, updated_at = now()
                """.trimIndent(),
            ).param("shop", shopId)
            .param("city", cityId.value)
            .param("gid", locationGid)
            .param("name", locationName)
            .update()
    }

    /** Replaces the shop's variant list with what Shopify returned; mappings of vanished variants go too. */
    fun replaceVariants(
        shopId: UUID,
        cityId: CityId?,
        variants: List<RemoteVariant>,
    ) {
        // A Postgres text[] literal; Shopify IDs hold no quotes or backslashes.
        val keep = variants.joinToString(",", "{", "}") { "\"${it.variantGid}\"" }
        jdbc
            .sql("DELETE FROM shopify_sku_map WHERE shop_id = :shop AND NOT (variant_gid = ANY (CAST(:keep AS text[])))")
            .param("shop", shopId)
            .param("keep", keep)
            .update()
        jdbc
            .sql("DELETE FROM shopify_variants WHERE shop_id = :shop AND NOT (variant_gid = ANY (CAST(:keep AS text[])))")
            .param("shop", shopId)
            .param("keep", keep)
            .update()
        variants.forEach { v ->
            jdbc
                .sql(
                    """
                    INSERT INTO shopify_variants (shop_id, variant_gid, city_id, product_title, variant_title, sku, barcode,
                        inventory_item_gid, price_paise)
                    VALUES (:shop, :gid, :city, :product, :variant, :sku, :barcode, :item, :price)
                    ON CONFLICT (shop_id, variant_gid) DO UPDATE SET product_title = excluded.product_title,
                        variant_title = excluded.variant_title, sku = excluded.sku, barcode = excluded.barcode,
                        inventory_item_gid = excluded.inventory_item_gid, price_paise = excluded.price_paise, synced_at = now()
                    """.trimIndent(),
                ).param("shop", shopId)
                .param("gid", v.variantGid)
                .param("city", cityId?.value)
                .param("product", v.productTitle)
                .param("variant", v.variantTitle)
                .param("sku", v.sku)
                .param("barcode", v.barcode)
                .param("item", v.inventoryItemGid)
                .param("price", v.pricePaise)
                .update()
        }
    }

    /** The shop's variants with their mapping, by product. */
    fun variants(shopId: UUID): List<VariantRow> =
        jdbc
            .sql(
                """
                SELECT v.*, m.sku_id, m.matched_by FROM shopify_variants v
                LEFT JOIN shopify_sku_map m ON m.shop_id = v.shop_id AND m.variant_gid = v.variant_gid
                WHERE v.shop_id = :shop ORDER BY v.product_title, v.variant_title NULLS FIRST
                """.trimIndent(),
            ).param("shop", shopId)
            .query { rs, _ ->
                VariantRow(
                    rs.getString("variant_gid"),
                    rs.getString("product_title"),
                    rs.getString("variant_title"),
                    rs.getString("sku"),
                    rs.getString("barcode"),
                    rs.getString("inventory_item_gid"),
                    rs.getObject("price_paise") as Long?,
                    rs.getObject("sku_id", UUID::class.java)?.let(::SkuId),
                    rs.getString("matched_by"),
                )
            }.list()

    /** Maps a variant to a SKU. */
    fun setMapping(
        shopId: UUID,
        cityId: CityId?,
        variantGid: String,
        skuId: SkuId,
        matchedBy: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO shopify_sku_map (shop_id, variant_gid, city_id, sku_id, matched_by) VALUES (:shop, :gid, :city, :sku, :by)
                ON CONFLICT (shop_id, variant_gid) DO UPDATE SET sku_id = excluded.sku_id, matched_by = excluded.matched_by,
                    mapped_at = now()
                """.trimIndent(),
            ).param("shop", shopId)
            .param("gid", variantGid)
            .param("city", cityId?.value)
            .param("sku", skuId.value)
            .param("by", matchedBy)
            .update()
    }

    /** Removes a variant's mapping (the variant is then ignored). */
    fun clearMapping(
        shopId: UUID,
        variantGid: String,
    ) {
        jdbc
            .sql("DELETE FROM shopify_sku_map WHERE shop_id = :shop AND variant_gid = :gid")
            .param("shop", shopId)
            .param("gid", variantGid)
            .update()
    }

    /** Variant GID → SKU for every mapped variant of the shop. */
    fun skuMap(shopId: UUID): Map<String, SkuId> =
        jdbc
            .sql("SELECT variant_gid, sku_id FROM shopify_sku_map WHERE shop_id = :shop")
            .param("shop", shopId)
            .query { rs, _ -> rs.getString("variant_gid") to SkuId(rs.getObject("sku_id", UUID::class.java)) }
            .list()
            .toMap()

    /** Shopify's `shop/redact`: deletes the store's products, matches and locations (orders stay for invoices). */
    fun forget(shopId: UUID) {
        listOf("shopify_sku_map", "shopify_variants", "shopify_locations").forEach { table ->
            jdbc.sql("DELETE FROM $table WHERE shop_id = :shop").param("shop", shopId).update()
        }
    }

    private fun shop(rs: ResultSet): ShopRow {
        val ciphertext = rs.getBytes("token_ciphertext")
        return ShopRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = rs.getObject("city_id", UUID::class.java)?.let(::CityId),
            shopDomain = rs.getString("shop_domain"),
            brandId = rs.getObject("brand_id", UUID::class.java)?.let(::BrandId),
            status = ShopStatus.valueOf(rs.getString("status")),
            token = ciphertext?.let { EncryptedDocument(it, rs.getBytes("token_iv"), rs.getString("token_key_version")) },
            scopes = rs.getString("scopes"),
            shopName = rs.getString("shop_name"),
            offerSameDay = rs.getBoolean("offer_same_day"),
            offerExpress = rs.getBoolean("offer_express"),
            sameDayRatePaise = rs.getObject("same_day_rate_paise") as Long?,
            expressRatePaise = rs.getObject("express_rate_paise") as Long?,
            carrierServiceId = rs.getString("carrier_service_id"),
            installedAt = rs.getTimestamp("installed_at").toInstant(),
            linkedAt = rs.getTimestamp("linked_at")?.toInstant(),
            uninstalledAt = rs.getTimestamp("uninstalled_at")?.toInstant(),
            tokenExpiresAt = rs.getTimestamp("token_expires_at")?.toInstant(),
            refreshToken =
                rs.getBytes("refresh_ciphertext")?.let {
                    EncryptedDocument(it, rs.getBytes("refresh_iv"), rs.getString("refresh_key_version"))
                },
            refreshExpiresAt = rs.getTimestamp("refresh_expires_at")?.toInstant(),
        )
    }
}
