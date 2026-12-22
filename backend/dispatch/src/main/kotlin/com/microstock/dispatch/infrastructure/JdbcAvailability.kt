// Database access for stockist availability and areas. Module: dispatch (module 5). Rules: DSP-01, DSP-07.

package com.microstock.dispatch.infrastructure

import com.microstock.dispatch.domain.Availability
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** A brand's commitment to an area (DSP-07). */
data class CommitmentRow(
    val id: UUID,
    val areaId: AreaId,
    val brandId: BrandId,
    val ordersPerMonth: Int,
    val recordedBy: String,
    val createdAt: Instant,
)

/** An area row with its boundary as longitude/latitude pairs. */
data class AreaRow(
    val id: AreaId,
    val cityId: CityId,
    val name: String,
    val status: String,
    val boundary: List<GeoPoint>,
)

/** Availability, areas and brand commitments. */
@Repository
class JdbcAvailability(
    private val jdbc: JdbcClient,
) {
    /** A stockist's saved availability with when it was last changed, or null if never set. */
    fun find(stockistId: StockistId): Pair<Availability, Instant>? =
        jdbc
            .sql("SELECT * FROM stockist_availability WHERE stockist_id = :id")
            .param("id", stockistId.value)
            .query { rs, _ ->
                Availability(
                    days =
                        rs
                            .getString("days")
                            .split(',')
                            .filter { it.isNotBlank() }
                            .map { DayOfWeek.valueOf(it) }
                            .toSet(),
                    packFrom = rs.getObject("pack_from", LocalTime::class.java),
                    packUntil = rs.getObject("pack_until", LocalTime::class.java),
                    maxOrdersPerSlot = rs.getInt("max_orders_per_slot"),
                    leaveFrom = rs.getObject("leave_from", LocalDate::class.java),
                    leaveUntil = rs.getObject("leave_until", LocalDate::class.java),
                ) to rs.getTimestamp("updated_at").toInstant()
            }.optional()
            .orElse(null)

    /** Saves (inserts or replaces) a stockist's availability. */
    fun save(
        stockistId: StockistId,
        cityId: CityId,
        availability: Availability,
        actor: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO stockist_availability (stockist_id, city_id, days, pack_from, pack_until, max_orders_per_slot,
                    leave_from, leave_until, updated_by)
                VALUES (:id, :cityId, :days, :from, :until, :max, :leaveFrom, :leaveUntil, :actor)
                ON CONFLICT (stockist_id) DO UPDATE SET days = excluded.days, pack_from = excluded.pack_from,
                    pack_until = excluded.pack_until, max_orders_per_slot = excluded.max_orders_per_slot,
                    leave_from = excluded.leave_from, leave_until = excluded.leave_until, updated_by = excluded.updated_by,
                    updated_at = now()
                """.trimIndent(),
            ).param("id", stockistId.value)
            .param("cityId", cityId.value)
            .param("days", availability.days.sorted().joinToString(",") { it.name })
            .param("from", availability.packFrom)
            .param("until", availability.packUntil)
            .param("max", availability.maxOrdersPerSlot)
            .param("leaveFrom", availability.leaveFrom)
            .param("leaveUntil", availability.leaveUntil)
            .param("actor", actor)
            .update()
    }

    /** Areas of a city with their boundaries, by name. */
    fun areas(cityId: CityId?): List<AreaRow> =
        jdbc
            .sql(
                """
                SELECT id, city_id, name, status, ST_AsText(boundary::geometry) AS wkt FROM areas
                WHERE CAST(:city AS uuid) IS NULL OR city_id = :city ORDER BY name
                """.trimIndent(),
            ).param("city", cityId?.value)
            .query { rs, _ ->
                AreaRow(
                    AreaId(rs.getObject("id", UUID::class.java)),
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    rs.getString("name"),
                    rs.getString("status"),
                    parsePolygon(rs.getString("wkt")),
                )
            }.list()

    /** One area, or null. */
    fun area(id: AreaId): AreaRow? = areas(null).firstOrNull { it.id == id }

    /** The PIN codes an area serves (Shopify delivery rates). */
    fun postcodes(id: AreaId): List<String> =
        jdbc
            .sql("SELECT unnest(postcodes) AS code FROM areas WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> rs.getString("code") }
            .list()

    /** Replaces the PIN codes an area serves. */
    fun setPostcodes(
        id: AreaId,
        postcodes: List<String>,
    ) {
        jdbc
            .sql("UPDATE areas SET postcodes = CAST(:codes AS text[]) WHERE id = :id")
            .param("id", id.value)
            .param("codes", postcodes.joinToString(",", "{", "}"))
            .update()
    }

    /** Creates an area (status `PLANNED`, DSP-07) from a closed ring of points. */
    fun insertArea(
        id: AreaId,
        cityId: CityId,
        name: String,
        boundary: List<GeoPoint>,
    ) {
        jdbc
            .sql("INSERT INTO areas (id, city_id, name, status, boundary) VALUES (:id, :city, :name, 'PLANNED', ST_GeogFromText(:wkt))")
            .param("id", id.value)
            .param("city", cityId.value)
            .param("name", name)
            .param("wkt", polygonWkt(boundary))
            .update()
    }

    /** Changes an area's name, status or boundary. */
    fun updateArea(
        id: AreaId,
        name: String,
        status: String,
        boundary: List<GeoPoint>,
    ) {
        jdbc
            .sql("UPDATE areas SET name = :name, status = :status, boundary = ST_GeogFromText(:wkt) WHERE id = :id")
            .param("id", id.value)
            .param("name", name)
            .param("status", status)
            .param("wkt", polygonWkt(boundary))
            .update()
    }

    /** The brands committed to an area. */
    fun commitments(areaId: AreaId): List<CommitmentRow> =
        jdbc
            .sql("SELECT * FROM area_brand_commitments WHERE area_id = :area ORDER BY created_at")
            .param("area", areaId.value)
            .query { rs, _ ->
                CommitmentRow(
                    rs.getObject("id", UUID::class.java),
                    AreaId(rs.getObject("area_id", UUID::class.java)),
                    BrandId(rs.getObject("brand_id", UUID::class.java)),
                    rs.getInt("orders_per_month"),
                    rs.getString("recorded_by"),
                    rs.getTimestamp("created_at").toInstant(),
                )
            }.list()

    /** Records (or updates) a brand's commitment to an area. */
    fun saveCommitment(
        cityId: CityId,
        areaId: AreaId,
        brandId: BrandId,
        ordersPerMonth: Int,
        actor: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO area_brand_commitments (id, city_id, area_id, brand_id, orders_per_month, recorded_by)
                VALUES (:id, :city, :area, :brand, :orders, :actor)
                ON CONFLICT (area_id, brand_id) DO UPDATE SET orders_per_month = excluded.orders_per_month,
                    recorded_by = excluded.recorded_by
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("city", cityId.value)
            .param("area", areaId.value)
            .param("brand", brandId.value)
            .param("orders", ordersPerMonth)
            .param("actor", actor)
            .update()
    }

    private fun polygonWkt(points: List<GeoPoint>): String {
        val ring = if (points.first() == points.last()) points else points + points.first()
        return "POLYGON((" + ring.joinToString(", ") { "${it.longitude} ${it.latitude}" } + "))"
    }

    private fun parsePolygon(wkt: String): List<GeoPoint> =
        wkt
            .substringAfter("((")
            .substringBefore("))")
            .split(',')
            .map { pair ->
                val (lng, lat) = pair.trim().split(' ').map(String::toDouble)
                GeoPoint(lat, lng)
            }
}
