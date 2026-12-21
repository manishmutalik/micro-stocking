// Answers city and area questions for other modules (shared ports AreaLocator and CityDirectory).
// Module: dispatch (module 5), which owns `cities` and `areas`. Added in build step 2 so stockist
// applications can be placed in an area and brands can sign up in a city.

package com.microstock.dispatch.infrastructure.geo

import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.AreaSummary
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.geo.CitySummary
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.time.ZoneId
import java.util.UUID

/** PostGIS-backed [AreaLocator] and [CityDirectory]. */
@Component
class JdbcGeography(
    private val jdbc: JdbcClient,
) : AreaLocator,
    CityDirectory {
    override fun areaContaining(
        cityId: CityId,
        point: GeoPoint,
    ): AreaSummary? =
        jdbc
            .sql(
                """
                SELECT id, city_id, name, status FROM areas
                WHERE city_id = :cityId AND ST_Covers(boundary, ST_GeogFromText(:point))
                ORDER BY name LIMIT 1
                """.trimIndent(),
            ).param("cityId", cityId.value)
            .param("point", point.toWkt())
            .query { rs, _ -> area(rs) }
            .optional()
            .orElse(null)

    override fun area(id: AreaId): AreaSummary? =
        jdbc
            .sql("SELECT id, city_id, name, status FROM areas WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> area(rs) }
            .optional()
            .orElse(null)

    override fun areasForPostcode(
        cityId: CityId,
        postcode: String,
    ): List<AreaSummary> =
        jdbc
            .sql("SELECT id, city_id, name, status FROM areas WHERE city_id = :cityId AND :code = ANY (postcodes) ORDER BY name")
            .param("cityId", cityId.value)
            .param("code", postcode.trim())
            .query { rs, _ -> area(rs) }
            .list()

    override fun cities(): List<CitySummary> =
        jdbc
            .sql("SELECT id, name, timezone FROM cities ORDER BY name")
            .query { rs, _ -> city(rs) }
            .list()

    override fun city(id: CityId): CitySummary? =
        jdbc
            .sql("SELECT id, name, timezone FROM cities WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> city(rs) }
            .optional()
            .orElse(null)

    private fun area(rs: ResultSet) =
        AreaSummary(
            id = AreaId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            name = rs.getString("name"),
            status = rs.getString("status"),
        )

    private fun city(rs: ResultSet) =
        CitySummary(
            id = CityId(rs.getObject("id", UUID::class.java)),
            name = rs.getString("name"),
            timezone = ZoneId.of(rs.getString("timezone")),
        )
}
