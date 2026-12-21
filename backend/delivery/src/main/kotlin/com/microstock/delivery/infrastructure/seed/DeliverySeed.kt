// Local and demo seed data for the delivery module: the Pune pilot's carriers. Porter, Borzo and
// Shadowfax are booked by hand until API access is granted (DLV-05); the test carrier `fake` stands in for
// an API carrier so the full flow (auto-booking, webhooks) can be tried end to end.

package com.microstock.delivery.infrastructure.seed

import com.microstock.delivery.infrastructure.CarrierRow
import com.microstock.delivery.infrastructure.JdbcDelivery
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SeedContributor
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Seeds the Pune carriers. Multi-drop support is to be confirmed with each carrier. */
@Component
class DeliverySeed(
    private val store: JdbcDelivery,
    private val jdbc: JdbcClient,
) : SeedContributor {
    override val module = "delivery"
    override val order = 70

    @Transactional
    override fun seed() {
        val city = PunePilotSeed.CITY_PUNE
        listOf(
            CarrierRow(city, "porter", "Porter", "MANUAL", supportsMultiDrop = true, enabled = true),
            CarrierRow(city, "borzo", "Borzo", "MANUAL", supportsMultiDrop = true, enabled = true),
            CarrierRow(city, "shadowfax", "Shadowfax", "MANUAL", supportsMultiDrop = false, enabled = true),
            CarrierRow(city, "fake", "Test carrier", "API", supportsMultiDrop = true, enabled = true),
        ).forEach(store::upsertCarrier)
    }

    override fun counts(): Map<String, Long> =
        mapOf(
            "carriers" to jdbc.sql("SELECT count(*) FROM carriers").query(Long::class.java).single(),
        )
}
