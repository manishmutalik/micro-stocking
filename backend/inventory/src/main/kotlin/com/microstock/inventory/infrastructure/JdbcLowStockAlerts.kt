// Database access for open low-stock alerts. Module: inventory (module 3).

package com.microstock.inventory.infrastructure

import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/** One row per SKU and area; `cleared_at` is null while the alert is open. */
@Repository
class JdbcLowStockAlerts(
    private val jdbc: JdbcClient,
) {
    /** Opens the alert; returns true only if it wasn't already open (so the event goes out once). */
    fun raise(
        skuId: SkuId,
        areaId: AreaId,
        cityId: CityId,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO low_stock_alerts (sku_id, area_id, city_id) VALUES (:sku, :area, :city)
                ON CONFLICT (sku_id, area_id) DO UPDATE SET raised_at = now(), cleared_at = NULL
                    WHERE low_stock_alerts.cleared_at IS NOT NULL
                """.trimIndent(),
            ).param("sku", skuId.value)
            .param("area", areaId.value)
            .param("city", cityId.value)
            .update() == 1

    /** Closes the alert if open. */
    fun clear(
        skuId: SkuId,
        areaId: AreaId,
    ) {
        jdbc
            .sql("UPDATE low_stock_alerts SET cleared_at = now() WHERE sku_id = :sku AND area_id = :area AND cleared_at IS NULL")
            .param("sku", skuId.value)
            .param("area", areaId.value)
            .update()
    }
}
