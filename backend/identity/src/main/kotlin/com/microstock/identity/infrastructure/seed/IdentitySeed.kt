// Local seed data for the identity module: three approved stockists (with their five approved
// checks), one pending stockist application, staff users and brand team admins.
// Module: identity (module 1). Rules: IDN-02 (seed stockists are approved only with all checks).

package com.microstock.identity.infrastructure.seed

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.domain.CheckStatus
import com.microstock.identity.domain.PhoneNumber
import com.microstock.identity.infrastructure.JdbcStockists
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SampleDocument
import com.microstock.shared.api.seed.SeedContributor
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Seeds identity data (all people are fictional). The three seed stockists are `APPROVED` and each
 * has five approved sample documents, so IDN-02 holds for seed data too. One extra application
 * waits for review so the ops approvals screen (O4) can be tried end to end.
 */
@Component
class IdentitySeed(
    private val jdbc: JdbcClient,
    private val stockists: JdbcStockists,
    private val cipher: DocumentCipher,
) : SeedContributor {
    override val module = "identity"
    override val order = 20

    private data class SeedStockist(
        val id: StockistId,
        val name: String,
        val phone: String,
        val address: String,
        val point: String,
        val status: StockistStatus,
    )

    private val seedStockists =
        listOf(
            SeedStockist(
                PunePilotSeed.STOCKIST_1,
                "Asha Deshpande",
                "+919800000001",
                "Flat 4, Lotus Court, Baner",
                "POINT(73.7800 18.5600)",
                StockistStatus.APPROVED,
            ),
            SeedStockist(
                PunePilotSeed.STOCKIST_2,
                "Ramesh Joshi",
                "+919800000002",
                "B-12, Green Acres, Baner",
                "POINT(73.7900 18.5650)",
                StockistStatus.APPROVED,
            ),
            SeedStockist(
                PunePilotSeed.STOCKIST_3,
                "Meera Patil",
                "+919800000003",
                "7 Sunrise Row, Baner",
                "POINT(73.7720 18.5700)",
                StockistStatus.APPROVED,
            ),
            SeedStockist(
                PunePilotSeed.STOCKIST_APPLICANT,
                "Kavita Deshmukh",
                "+919800000011",
                "A-302, Palash Heights, Baner",
                "POINT(73.7850 18.5620)",
                StockistStatus.APPLIED,
            ),
        )

    /** Brand admins of the seed brands; sign in to the brand portal with these phones and the dev OTP. */
    private val brandAdmins =
        listOf(
            Triple(PunePilotSeed.BRAND_SAFFRON_HEARTH, "+919810000001", "Nikhil Rane"),
            Triple(PunePilotSeed.BRAND_MONSOON_MILL, "+919810000002", "Sunita Kale"),
            Triple(PunePilotSeed.BRAND_LITTLE_GHEE_FARM, "+919810000003", "Vivek Gokhale"),
            Triple(PunePilotSeed.BRAND_APPLICANT, "+919810000011", "Anjali Rao"),
        )

    @Transactional
    override fun seed() {
        seedStockists.forEach(::seedStockist)
        brandAdmins.forEach { (brand, phone, name) -> seedBrandAdmin(brand, phone, name) }
        seedStaff(OPS_ID, "ops@microstock.example", "Priya Ops", "ops")
        seedStaff(ADMIN_ID, "admin@microstock.example", "Arjun Admin", "admin")
    }

    override fun counts(): Map<String, Long> =
        mapOf(
            "stockists" to
                jdbc.sql("SELECT count(*) FROM stockist_profiles WHERE status = 'APPROVED'").query(Long::class.java).single(),
        )

    private fun seedStockist(s: SeedStockist) {
        val inserted =
            jdbc
                .sql(
                    """
                    INSERT INTO stockist_profiles (id, city_id, area_id, display_name, phone, address, location, status,
                                                   storage_point, approved_at)
                    VALUES (:id, :cityId, :areaId, :name, :phone, :address, ST_GeogFromText(:point), :status,
                            'Spare-room cupboard', CASE WHEN :status = 'APPROVED' THEN now() END)
                    ON CONFLICT (id) DO NOTHING
                    """.trimIndent(),
                ).param("id", s.id.value)
                .param("cityId", PunePilotSeed.CITY_PUNE.value)
                .param("areaId", PunePilotSeed.AREA_BANER.value)
                .param("name", s.name)
                .param("phone", s.phone)
                .param("address", s.address)
                .param("point", s.point)
                .param("status", s.status.name)
                .update()
        // Step-1 databases already hold the approved stockists without documents: add them once.
        if (inserted == 0 && stockists.documents(s.id).isNotEmpty()) return
        val profile = requireNotNull(stockists.find(s.id))
        val checkStatus = if (s.status == StockistStatus.APPROVED) CheckStatus.APPROVED else CheckStatus.PENDING
        StockistCheck.entries.forEach { check ->
            val bytes = SampleDocument.png(check.label, s.name)
            stockists.upsertDocument(
                profile,
                check,
                "${check.name.lowercase()}.png",
                "image/png",
                bytes.size,
                cipher.encrypt(bytes),
                checkStatus,
            )
        }
    }

    private fun seedBrandAdmin(
        brand: BrandId,
        phone: String,
        name: String,
    ) {
        val userId = UUID.nameUUIDFromBytes("user:$phone".toByteArray())
        jdbc
            .sql("INSERT INTO users (id, phone, display_name) VALUES (:id, :phone, :name) ON CONFLICT DO NOTHING")
            .param("id", userId)
            .param("phone", PhoneNumber.parse(phone).value)
            .param("name", name)
            .update()
        jdbc
            .sql(
                """
                INSERT INTO brand_users (id, city_id, brand_id, user_id, phone, display_name, brand_role, status, invited_by)
                VALUES (:id, :cityId, :brandId, :userId, :phone, :name, 'ADMIN', 'ACTIVE', 'seed')
                ON CONFLICT DO NOTHING
                """.trimIndent(),
            ).param("id", UUID.nameUUIDFromBytes("brand-user:$phone".toByteArray()))
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("brandId", brand.value)
            .param("userId", userId)
            .param("phone", phone)
            .param("name", name)
            .update()
    }

    private fun seedStaff(
        id: UUID,
        email: String,
        name: String,
        role: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO staff_users (id, city_id, email, display_name, roles)
                VALUES (:id, :cityId, :email, :name, ARRAY[:role]) ON CONFLICT DO NOTHING
                """.trimIndent(),
            ).param("id", id)
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("email", email)
            .param("name", name)
            .param("role", role)
            .update()
    }

    private companion object {
        val OPS_ID: UUID = UUID.fromString("00000000-0000-7000-8000-000000000901")
        val ADMIN_ID: UUID = UUID.fromString("00000000-0000-7000-8000-000000000902")
    }
}
