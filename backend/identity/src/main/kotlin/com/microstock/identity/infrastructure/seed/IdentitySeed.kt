// Local seed data for the identity module: three approved stockists in the Baner area.

package com.microstock.identity.infrastructure.seed

import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SeedContributor
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Seeds 3 stockists (fictional people). They are marked APPROVED so later steps have someone to
 * assign stock to locally; IDN-02's five verification checks arrive with the documents table in step 2.
 */
@Component
class IdentitySeed(
    private val jdbc: JdbcClient,
) : SeedContributor {
    override val module = "identity"
    override val order = 20

    private data class SeedStockist(
        val id: StockistId,
        val name: String,
        val phone: String,
        val address: String,
        val point: String,
    )

    private val stockists =
        listOf(
            SeedStockist(
                PunePilotSeed.STOCKIST_1,
                "Asha Deshpande",
                "+919800000001",
                "Flat 4, Lotus Court, Baner",
                "POINT(73.7800 18.5600)",
            ),
            SeedStockist(PunePilotSeed.STOCKIST_2, "Ramesh Joshi", "+919800000002", "B-12, Green Acres, Baner", "POINT(73.7900 18.5650)"),
            SeedStockist(PunePilotSeed.STOCKIST_3, "Meera Patil", "+919800000003", "7 Sunrise Row, Baner", "POINT(73.7720 18.5700)"),
        )

    @Transactional
    override fun seed() {
        stockists.forEach { s ->
            jdbc
                .sql(
                    """
                    INSERT INTO stockist_profiles (id, city_id, area_id, display_name, phone, address, location, status)
                    VALUES (:id, :cityId, :areaId, :name, :phone, :address, ST_GeogFromText(:point), 'APPROVED')
                    ON CONFLICT (id) DO NOTHING
                    """.trimIndent(),
                ).param("id", s.id.value)
                .param("cityId", PunePilotSeed.CITY_PUNE.value)
                .param("areaId", PunePilotSeed.AREA_BANER.value)
                .param("name", s.name)
                .param("phone", s.phone)
                .param("address", s.address)
                .param("point", s.point)
                .update()
        }
    }

    override fun counts(): Map<String, Long> =
        mapOf("stockists" to jdbc.sql("SELECT count(*) FROM stockist_profiles").query(Long::class.java).single())
}
