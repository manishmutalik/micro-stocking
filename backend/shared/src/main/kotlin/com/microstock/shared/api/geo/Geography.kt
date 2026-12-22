// Ports for city and area lookups that several modules need. Module: shared (module 0).
// Implemented by the dispatch module (which owns `cities` and `areas`); defined here so identity
// and catalogue can use them without a Gradle dependency on dispatch (dispatch will depend on them).

package com.microstock.shared.api.geo

import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import java.time.ZoneId

/**
 * A point on the map (WGS 84).
 *
 * @property latitude degrees north, -90 to 90
 * @property longitude degrees east, -180 to 180
 * @throws IllegalArgumentException if either value is out of range
 */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
) {
    init {
        require(latitude in -MAX_LATITUDE..MAX_LATITUDE) { "Latitude must be between -90 and 90" }
        require(longitude in -MAX_LONGITUDE..MAX_LONGITUDE) { "Longitude must be between -180 and 180" }
    }

    /** Well-known text for PostGIS, e.g. `POINT(73.78 18.56)` (longitude first). */
    fun toWkt(): String = "POINT($longitude $latitude)"

    private companion object {
        const val MAX_LATITUDE = 90.0
        const val MAX_LONGITUDE = 180.0
    }
}

/** A delivery area as other modules see it. */
data class AreaSummary(
    val id: AreaId,
    val cityId: CityId,
    val name: String,
    val status: String,
)

/** A city as other modules see it. */
data class CitySummary(
    val id: CityId,
    val name: String,
    val timezone: ZoneId,
)

/** Finds the delivery area that contains a point. */
interface AreaLocator {
    /** The area in [cityId] whose boundary covers [point], or null if the point is outside every area. */
    fun areaContaining(
        cityId: CityId,
        point: GeoPoint,
    ): AreaSummary?

    /** One area by ID, or null. */
    fun area(id: AreaId): AreaSummary?

    /** The areas of [cityId] that serve PIN code [postcode] (any status), by name. */
    fun areasForPostcode(
        cityId: CityId,
        postcode: String,
    ): List<AreaSummary>
}

/** Lists the cities the network operates in. */
interface CityDirectory {
    /** Every city, by name. */
    fun cities(): List<CitySummary>

    /** One city, or null if there is no such city. */
    fun city(id: CityId): CitySummary?
}

/** Straight-line distance on the earth's surface (haversine), good enough for ranking nearby stockists. */
object GeoDistance {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Metres between two points given in degrees. */
    fun meters(
        latitudeA: Double,
        longitudeA: Double,
        latitudeB: Double,
        longitudeB: Double,
    ): Double {
        val dLat = Math.toRadians(latitudeB - latitudeA)
        val dLng = Math.toRadians(longitudeB - longitudeA)
        val h =
            Math.sin(dLat / 2).let { it * it } +
                Math.cos(Math.toRadians(latitudeA)) * Math.cos(Math.toRadians(latitudeB)) * Math.sin(dLng / 2).let { it * it }
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(h))
    }
}
