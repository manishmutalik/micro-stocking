// Database access for brands' return requests. Module: inventory (module 3). Rule: IDN-03.

package com.microstock.inventory.infrastructure

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

/** Life cycle of a return request. */
enum class ReturnStatus { REQUESTED, DONE, CANCELLED }

/** A return request row. [stockistId] and [batchId] are null when the brand leaves the choice to ops. */
data class ReturnRow(
    val id: UUID,
    val cityId: CityId,
    val brandId: BrandId,
    val skuId: SkuId,
    val stockistId: StockistId?,
    val batchId: StockBatchId?,
    val units: Int,
    val reason: String,
    val status: ReturnStatus,
    val requestedBy: String,
    val createdAt: Instant,
)

/** Return requests. */
@Repository
class JdbcReturnRequests(
    private val jdbc: JdbcClient,
) {
    /** Saves a new request. */
    fun insert(row: ReturnRow) {
        jdbc
            .sql(
                """
                INSERT INTO return_requests (id, city_id, brand_id, sku_id, stockist_id, batch_id, units, reason, status, requested_by)
                VALUES (:id, :cityId, :brandId, :skuId, :stockistId, :batchId, :units, :reason, :status, :by)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("brandId", row.brandId.value)
            .param("skuId", row.skuId.value)
            .param("stockistId", row.stockistId?.value)
            .param("batchId", row.batchId?.value)
            .param("units", row.units)
            .param("reason", row.reason)
            .param("status", row.status.name)
            .param("by", row.requestedBy)
            .update()
    }

    /** One request, or null. */
    fun find(id: UUID): ReturnRow? =
        jdbc
            .sql("SELECT * FROM return_requests WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** IDN-03: one brand's requests, or every open one for ops when [brandId] is null. */
    fun list(brandId: BrandId?): List<ReturnRow> =
        jdbc
            .sql(
                """
                SELECT * FROM return_requests
                WHERE (:brand::uuid IS NULL AND status = 'REQUESTED') OR brand_id = :brand
                ORDER BY created_at DESC LIMIT 100
                """.trimIndent(),
            ).param("brand", brandId?.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** Closes a request. */
    fun close(
        id: UUID,
        status: ReturnStatus,
    ) {
        jdbc
            .sql("UPDATE return_requests SET status = :status, closed_at = now() WHERE id = :id")
            .param("id", id)
            .param("status", status.name)
            .update()
    }

    private fun row(rs: ResultSet) =
        ReturnRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            skuId = SkuId(rs.getObject("sku_id", UUID::class.java)),
            stockistId = rs.getObject("stockist_id", UUID::class.java)?.let(::StockistId),
            batchId = rs.getObject("batch_id", UUID::class.java)?.let(::StockBatchId),
            units = rs.getInt("units"),
            reason = rs.getString("reason"),
            status = ReturnStatus.valueOf(rs.getString("status")),
            requestedBy = rs.getString("requested_by"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )
}
