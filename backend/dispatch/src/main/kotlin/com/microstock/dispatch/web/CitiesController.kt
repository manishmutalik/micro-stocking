// Public list of cities and their areas, used by brand sign-up and stockist applications.
// Module: dispatch (module 5). Added in build step 2; area management (POST/PATCH /areas) is step 5.

package com.microstock.dispatch.web

import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * A city with its delivery areas.
 *
 * @property timezone IANA time zone, e.g. `Asia/Kolkata`
 */
data class CityView(
    val id: CityId,
    val name: String,
    val state: String,
    val timezone: String,
    val areas: List<AreaView>,
)

/** A delivery area: planned, open or paused (DSP-07). */
data class AreaView(
    val id: AreaId,
    val name: String,
    val status: String,
)

/** `GET /api/v1/cities`: no personal data, so it is public. */
@RestController
@RequestMapping("/api/v1/cities")
class CitiesController(
    private val jdbc: JdbcClient,
) {
    /** Lists every city the network operates in, with its areas. */
    @GetMapping
    fun list(): List<CityView> {
        val areas =
            jdbc
                .sql("SELECT id, city_id, name, status FROM areas ORDER BY name")
                .query { rs, _ ->
                    rs.getObject("city_id", UUID::class.java) to
                        AreaView(AreaId(rs.getObject("id", UUID::class.java)), rs.getString("name"), rs.getString("status"))
                }.list()
                .groupBy({ it.first }, { it.second })
        return jdbc
            .sql("SELECT id, name, state, timezone FROM cities ORDER BY name")
            .query { rs, _ ->
                val id = rs.getObject("id", UUID::class.java)
                CityView(CityId(id), rs.getString("name"), rs.getString("state"), rs.getString("timezone"), areas[id].orEmpty())
            }.list()
    }
}
