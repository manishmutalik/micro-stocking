// Storefront carts and their lines. Module: orders (module 4). Rules: ORD-01.

package com.microstock.orders.infrastructure

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CartId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/** A cart row. ORD-01: one brand per cart. */
data class CartRow(
    val id: CartId,
    val cityId: CityId,
    val brandId: BrandId,
    val status: String,
)

/** One SKU and quantity in a cart. */
data class CartLineRow(
    val skuId: SkuId,
    val quantity: Int,
)

/** Carts and cart lines. */
@Repository
class JdbcCarts(
    private val jdbc: JdbcClient,
) {
    /** Creates an empty open cart. */
    fun create(row: CartRow) {
        jdbc
            .sql("INSERT INTO carts (id, city_id, brand_id, status) VALUES (:id, :cityId, :brandId, :status)")
            .param("id", row.id.value)
            .param("cityId", row.cityId.value)
            .param("brandId", row.brandId.value)
            .param("status", row.status)
            .update()
    }

    /** One cart, or null. */
    fun find(id: CartId): CartRow? =
        jdbc
            .sql("SELECT * FROM carts WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ ->
                CartRow(
                    CartId(rs.getObject("id", UUID::class.java)),
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    BrandId(rs.getObject("brand_id", UUID::class.java)),
                    rs.getString("status"),
                )
            }.optional()
            .orElse(null)

    /** The cart's lines in the order they were first added. */
    fun lines(id: CartId): List<CartLineRow> =
        jdbc
            .sql("SELECT sku_id, quantity FROM cart_lines WHERE cart_id = :id ORDER BY position")
            .param("id", id.value)
            .query { rs, _ -> CartLineRow(SkuId(rs.getObject("sku_id", UUID::class.java)), rs.getInt("quantity")) }
            .list()

    /** Replaces the cart's lines, keeping the position of SKUs that stay. */
    fun replaceLines(
        id: CartId,
        lines: List<CartLineRow>,
    ) {
        val positions = lines.mapIndexed { index, line -> line.skuId to index }.toMap()
        jdbc
            .sql("DELETE FROM cart_lines WHERE cart_id = :id AND NOT (sku_id = ANY(:keep))")
            .param("id", id.value)
            .param("keep", lines.map { it.skuId.value }.toTypedArray())
            .update()
        lines.forEach { line ->
            jdbc
                .sql(
                    """
                    INSERT INTO cart_lines (cart_id, city_id, sku_id, quantity, position)
                    VALUES (:id, (SELECT city_id FROM carts WHERE id = :id), :sku, :quantity,
                            (SELECT COALESCE(max(position) + 1, :fallback) FROM cart_lines WHERE cart_id = :id))
                    ON CONFLICT (cart_id, sku_id) DO UPDATE SET quantity = excluded.quantity
                    """.trimIndent(),
                ).param("id", id.value)
                .param("sku", line.skuId.value)
                .param("quantity", line.quantity)
                .param("fallback", positions.getValue(line.skuId))
                .update()
        }
        jdbc.sql("UPDATE carts SET updated_at = now() WHERE id = :id").param("id", id.value).update()
    }

    /** Marks the cart as turned into an order; it can no longer change. */
    fun markCheckedOut(id: CartId) {
        jdbc.sql("UPDATE carts SET status = 'CHECKED_OUT', updated_at = now() WHERE id = :id").param("id", id.value).update()
    }
}
