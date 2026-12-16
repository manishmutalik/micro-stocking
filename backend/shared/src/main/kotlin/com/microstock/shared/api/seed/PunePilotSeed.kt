// Fixed IDs of the local seed data, shared so modules can refer to each other's seed rows
// without reading each other's tables. Module: shared (module 0).

package com.microstock.shared.api.seed

import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import java.util.UUID

/**
 * The Pune pilot seed: 1 city, 1 area, 3 approved stockists, 3 verified brands (20 SKUs live in
 * catalogue), plus one pending stockist application and one pending brand for the approvals demo.
 */
object PunePilotSeed {
    val CITY_PUNE = CityId(UUID.fromString("00000000-0000-7000-8000-000000000001"))
    val AREA_BANER = AreaId(UUID.fromString("00000000-0000-7000-8000-000000000101"))

    val STOCKIST_1 = StockistId(UUID.fromString("00000000-0000-7000-8000-000000000201"))
    val STOCKIST_2 = StockistId(UUID.fromString("00000000-0000-7000-8000-000000000202"))
    val STOCKIST_3 = StockistId(UUID.fromString("00000000-0000-7000-8000-000000000203"))

    /** A stockist application waiting for review, so the ops approvals screen has work locally (step 2). */
    val STOCKIST_APPLICANT = StockistId(UUID.fromString("00000000-0000-7000-8000-000000000211"))

    val BRAND_SAFFRON_HEARTH = BrandId(UUID.fromString("00000000-0000-7000-8000-000000000301"))
    val BRAND_MONSOON_MILL = BrandId(UUID.fromString("00000000-0000-7000-8000-000000000302"))
    val BRAND_LITTLE_GHEE_FARM = BrandId(UUID.fromString("00000000-0000-7000-8000-000000000303"))

    /** A brand sign-up waiting for verification, so the ops approvals screen has work locally (step 2). */
    val BRAND_APPLICANT = BrandId(UUID.fromString("00000000-0000-7000-8000-000000000311"))
}
