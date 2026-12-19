// Database access for SKUs and their images. Module: catalogue (module 2).
// Rules: CAT-03 and IDN-03 (every list query is filtered by brand).

package com.microstock.catalogue.infrastructure

import com.microstock.catalogue.api.SkuStatus
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

/** A SKU row. */
data class SkuRow(
    val id: SkuId,
    val cityId: CityId,
    val brandId: BrandId,
    val name: String,
    val packSize: String,
    val mrp: Money,
    val sellingPrice: Money,
    val weightGrams: Int,
    val shelfLifeMonths: Int,
    val barcode: String,
    val coldChain: Boolean,
    val status: SkuStatus,
    val updatedAt: Instant,
)

/** An image of a SKU. */
data class SkuImageRow(
    val id: UUID,
    val skuId: SkuId,
    val storageKey: String,
    val contentType: String,
    val position: Int,
)

/** SKUs and SKU images. */
@Repository
class JdbcSkus(
    private val jdbc: JdbcClient,
) {
    /** One SKU, or null. */
    fun find(id: SkuId): SkuRow? =
        jdbc
            .sql("SELECT * FROM skus WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** SKUs of one brand only (CAT-03, IDN-03), optionally only [status]. */
    fun listForBrand(
        brandId: BrandId,
        status: SkuStatus? = null,
    ): List<SkuRow> =
        jdbc
            .sql("SELECT * FROM skus WHERE brand_id = :brandId AND (:status::text IS NULL OR status = :status) ORDER BY name, pack_size")
            .param("brandId", brandId.value)
            .param("status", status?.name)
            .query { rs, _ -> row(rs) }
            .list()

    /** Whether another SKU already uses [barcode]. */
    fun barcodeTaken(
        barcode: String,
        except: SkuId? = null,
    ): Boolean =
        jdbc
            .sql("SELECT count(*) FROM skus WHERE barcode = :barcode AND (:except::uuid IS NULL OR id <> :except)")
            .param("barcode", barcode)
            .param("except", except?.value)
            .query(Long::class.java)
            .single() > 0

    /** Inserts a new SKU. */
    fun insert(row: SkuRow) {
        jdbc
            .sql(
                """
                INSERT INTO skus (id, city_id, brand_id, name, pack_size, mrp_paise, selling_price_paise, weight_grams,
                                  shelf_life_months, barcode, cold_chain, status)
                VALUES (:id, :cityId, :brandId, :name, :packSize, :mrp, :price, :weight, :shelfLife, :barcode, :coldChain, :status)
                """.trimIndent(),
            ).params(params(row))
            .update()
    }

    /** Saves every editable field of [row]. */
    fun update(row: SkuRow) {
        jdbc
            .sql(
                """
                UPDATE skus SET name = :name, pack_size = :packSize, mrp_paise = :mrp, selling_price_paise = :price,
                    weight_grams = :weight, shelf_life_months = :shelfLife, barcode = :barcode, cold_chain = :coldChain,
                    status = :status, updated_at = now(),
                    deactivated_at = CASE WHEN :status = 'INACTIVE' THEN COALESCE(deactivated_at, now()) END
                WHERE id = :id
                """.trimIndent(),
            ).params(params(row))
            .update()
    }

    /** Images of the given SKUs, in display order. */
    fun images(skuIds: Collection<SkuId>): List<SkuImageRow> {
        if (skuIds.isEmpty()) return emptyList()
        return jdbc
            .sql("SELECT * FROM sku_images WHERE sku_id IN (:ids) ORDER BY sku_id, position")
            .param("ids", skuIds.map { it.value })
            .query { rs, _ ->
                SkuImageRow(
                    rs.getObject("id", UUID::class.java),
                    SkuId(rs.getObject("sku_id", UUID::class.java)),
                    rs.getString("storage_key"),
                    rs.getString("content_type"),
                    rs.getInt("position"),
                )
            }.list()
    }

    /** Storefront descriptions of the given SKUs; SKUs without one are left out. */
    fun descriptions(skuIds: Collection<SkuId>): Map<SkuId, String> {
        if (skuIds.isEmpty()) return emptyMap()
        return jdbc
            .sql("SELECT id, description FROM skus WHERE id IN (:ids) AND description IS NOT NULL")
            .param("ids", skuIds.map { it.value })
            .query { rs, _ -> SkuId(rs.getObject("id", UUID::class.java)) to rs.getString("description") }
            .list()
            .toMap()
    }

    /** Adds an image after the SKU's existing ones. */
    fun addImage(
        sku: SkuRow,
        storageKey: String,
        contentType: String,
    ): SkuImageRow {
        val id = UUID.randomUUID()
        val position =
            jdbc
                .sql("SELECT COALESCE(max(position) + 1, 0) FROM sku_images WHERE sku_id = :sku")
                .param("sku", sku.id.value)
                .query(Int::class.java)
                .single()
        jdbc
            .sql(
                """
                INSERT INTO sku_images (id, city_id, sku_id, storage_key, content_type, position)
                VALUES (:id, :cityId, :sku, :key, :type, :position)
                """.trimIndent(),
            ).param("id", id)
            .param("cityId", sku.cityId.value)
            .param("sku", sku.id.value)
            .param("key", storageKey)
            .param("type", contentType)
            .param("position", position)
            .update()
        return SkuImageRow(id, sku.id, storageKey, contentType, position)
    }

    private fun params(row: SkuRow): Map<String, Any?> =
        mapOf(
            "id" to row.id.value,
            "cityId" to row.cityId.value,
            "brandId" to row.brandId.value,
            "name" to row.name,
            "packSize" to row.packSize,
            "mrp" to row.mrp.paise,
            "price" to row.sellingPrice.paise,
            "weight" to row.weightGrams,
            "shelfLife" to row.shelfLifeMonths,
            "barcode" to row.barcode,
            "coldChain" to row.coldChain,
            "status" to row.status.name,
        )

    private fun row(rs: ResultSet) =
        SkuRow(
            id = SkuId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            name = rs.getString("name"),
            packSize = rs.getString("pack_size"),
            mrp = Money(rs.getLong("mrp_paise")),
            sellingPrice = Money(rs.getLong("selling_price_paise")),
            weightGrams = rs.getInt("weight_grams"),
            shelfLifeMonths = rs.getInt("shelf_life_months"),
            barcode = rs.getString("barcode"),
            coldChain = rs.getBoolean("cold_chain"),
            status = SkuStatus.valueOf(rs.getString("status")),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
}
