// Local seed data for the dispatch module: the Pune city and one delivery area (Baner).

package com.microstock.dispatch.infrastructure.seed

import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SeedContributor
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Seeds 1 city and 1 area. The area is a rough polygon around Baner, Pune, for local testing only. */
@Component
class DispatchSeed(
    private val jdbc: JdbcClient,
) : SeedContributor {
    override val module = "dispatch"
    override val order = 10

    @Transactional
    override fun seed() {
        jdbc
            .sql(
                """
                INSERT INTO cities (id, city_id, name, state, timezone)
                VALUES (:id, :id, 'Pune', 'Maharashtra', 'Asia/Kolkata') ON CONFLICT (id) DO NOTHING
                """.trimIndent(),
            ).param("id", PunePilotSeed.CITY_PUNE.value)
            .update()
        // DSP-07: an area opens only with enough committed brands; the seed marks it OPEN so local
        // development can place orders. Real areas start as PLANNED.
        jdbc
            .sql(
                """
                INSERT INTO areas (id, city_id, name, status, boundary, postcodes)
                VALUES (:id, :cityId, 'Baner', 'OPEN', ST_GeogFromText(:polygon), '{411045}') ON CONFLICT (id) DO NOTHING
                """.trimIndent(),
            ).param("id", PunePilotSeed.AREA_BANER.value)
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("polygon", BANER_POLYGON)
            .update()
    }

    override fun counts(): Map<String, Long> =
        mapOf(
            "cities" to count("cities"),
            "areas" to count("areas"),
        )

    private fun count(table: String): Long = jdbc.sql("SELECT count(*) FROM $table").query(Long::class.java).single()

    private companion object {
        // Longitude latitude pairs, closed ring.
        const val BANER_POLYGON =
            "POLYGON((73.7650 18.5500, 73.8000 18.5500, 73.8000 18.5750, 73.7650 18.5750, 73.7650 18.5500))"
    }
}
