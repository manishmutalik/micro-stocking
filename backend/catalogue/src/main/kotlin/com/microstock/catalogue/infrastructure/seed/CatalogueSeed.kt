// Local seed data for the catalogue module: 3 fictional verified brands with 20 SKUs, plus one
// brand sign-up waiting for verification (for the ops approvals demo). Rules: CAT-01, CAT-02.

package com.microstock.catalogue.infrastructure.seed

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.domain.CheckStatus
import com.microstock.catalogue.infrastructure.JdbcBrands
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SampleDocument
import com.microstock.shared.api.seed.SeedContributor
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Seeds 3 verified brands (two Storefront, one Fulfil) and 20 shelf-stable SKUs. Verified brands get
 * their three approved sample documents (CAT-02 holds for seed data too). One more brand, Millet
 * Mornings, is `PENDING` with three documents to review.
 */
@Component
class CatalogueSeed(
    private val jdbc: JdbcClient,
    private val settings: SettingsService,
    private val brands: JdbcBrands,
    private val cipher: DocumentCipher,
) : SeedContributor {
    override val module = "catalogue"
    override val order = 30

    @Transactional
    override fun seed() {
        CatalogueSeedData.brands.forEach(::insertBrand)
        CatalogueSeedData.brands.forEach(::seedDocuments)
        // CAT-01: even seed SKUs must meet `shelfLife.minMonthsAtInbound` (Business settings) and
        // must not need a cold chain, so local data never contains products the network would refuse.
        val minShelfLife = settings.number(SettingKey.SHELF_LIFE_MIN_MONTHS_AT_INBOUND)
        CatalogueSeedData.skus.forEach { sku ->
            check(sku.shelfLifeMonths >= minShelfLife && !sku.coldChain) { "Seed SKU ${sku.name} breaks CAT-01" }
            insertSku(sku)
        }
    }

    override fun counts(): Map<String, Long> =
        mapOf(
            "brands" to jdbc.sql("SELECT count(*) FROM brands WHERE status = 'VERIFIED'").query(Long::class.java).single(),
            "skus" to jdbc.sql("SELECT count(*) FROM skus").query(Long::class.java).single(),
        )

    private fun insertBrand(brand: CatalogueSeedData.SeedBrand) {
        jdbc
            .sql(
                """
                INSERT INTO brands (id, city_id, legal_name, display_name, slug, gstin, fssai_licence, plan, status,
                                    contact_name, bank_account_name, bank_ifsc, bank_account_last4, verified_at)
                VALUES (:id, :cityId, :legalName, :displayName, :slug, :gstin, :fssai, :plan, :status,
                        :contact, :legalName, 'HDFC0000001', :last4, CASE WHEN :status = 'VERIFIED' THEN now() END)
                ON CONFLICT (id) DO NOTHING
                """.trimIndent(),
            ).param("id", brand.id.value)
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("legalName", brand.legalName)
            .param("displayName", brand.displayName)
            .param("slug", brand.slug)
            .param("gstin", brand.gstin)
            .param("fssai", brand.fssai)
            .param("plan", brand.plan)
            .param("status", brand.status)
            .param("contact", brand.contact)
            .param(
                "last4",
                brand.gstin
                    .takeLast(4)
                    .filter(Char::isDigit)
                    .padStart(4, '0'),
            ).update()
    }

    // Verified seed brands get approved documents; the pending one gets documents waiting for review.
    private fun seedDocuments(brand: CatalogueSeedData.SeedBrand) {
        if (brands.documents(brand.id).isNotEmpty()) return
        val row = requireNotNull(brands.find(brand.id))
        val status = if (brand.status == "VERIFIED") CheckStatus.APPROVED else CheckStatus.PENDING
        BrandCheck.entries.forEach { check ->
            val bytes = SampleDocument.png(check.label, brand.legalName)
            brands.upsertDocument(row, check, "${check.name.lowercase()}.png", "image/png", bytes.size, cipher.encrypt(bytes), status)
        }
    }

    private fun insertSku(sku: CatalogueSeedData.SeedSku) {
        jdbc
            .sql(
                """
                INSERT INTO skus (id, city_id, brand_id, name, pack_size, mrp_paise, selling_price_paise, weight_grams,
                                  shelf_life_months, barcode, cold_chain, status)
                VALUES (:id, :cityId, :brandId, :name, :packSize, :mrp, :price, :weight, :shelfLife, :barcode, :coldChain, 'ACTIVE')
                ON CONFLICT (id) DO NOTHING
                """.trimIndent(),
            ).param("id", UUID.nameUUIDFromBytes("sku:${sku.barcode}".toByteArray()))
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("brandId", sku.brandId.value)
            .param("name", sku.name)
            .param("packSize", sku.packSize)
            .param("mrp", sku.mrp.paise)
            .param("price", sku.price.paise)
            .param("weight", sku.weightGrams)
            .param("shelfLife", sku.shelfLifeMonths)
            .param("barcode", sku.barcode)
            .param("coldChain", sku.coldChain)
            .update()
    }
}

/** The seed rows themselves. All brands and products are fictional. */
internal object CatalogueSeedData {
    data class SeedBrand(
        val id: BrandId,
        val legalName: String,
        val displayName: String,
        val slug: String,
        val gstin: String,
        val fssai: String,
        val plan: String,
        val contact: String,
        val status: String = "VERIFIED",
    )

    data class SeedSku(
        val brandId: BrandId,
        val name: String,
        val packSize: String,
        val mrp: Money,
        val price: Money,
        val weightGrams: Int,
        val shelfLifeMonths: Int,
        val barcode: String,
        val coldChain: Boolean = false,
    )

    val brands =
        listOf(
            SeedBrand(
                PunePilotSeed.BRAND_SAFFRON_HEARTH,
                "Saffron Hearth Foods LLP",
                "Saffron Hearth",
                "saffron-hearth",
                "27AAAAA0000A1Z5",
                "11500000000001",
                "STOREFRONT",
                "Nikhil Rane",
            ),
            SeedBrand(
                PunePilotSeed.BRAND_MONSOON_MILL,
                "Monsoon Mill Private Limited",
                "Monsoon Mill",
                "monsoon-mill",
                "27BBBBB0000B1Z5",
                "11500000000002",
                "STOREFRONT",
                "Sunita Kale",
            ),
            SeedBrand(
                PunePilotSeed.BRAND_LITTLE_GHEE_FARM,
                "Little Ghee Farm LLP",
                "Little Ghee Farm",
                "little-ghee-farm",
                "27CCCCC0000C1Z5",
                "11500000000003",
                "FULFIL",
                "Vivek Gokhale",
            ),
            SeedBrand(
                PunePilotSeed.BRAND_APPLICANT,
                "Millet Mornings Foods Private Limited",
                "Millet Mornings",
                "millet-mornings",
                "27DDDDD0000D1Z5",
                "11500000000004",
                "STOREFRONT",
                "Anjali Rao",
                status = "PENDING",
            ),
        )

    private val saffron = PunePilotSeed.BRAND_SAFFRON_HEARTH
    private val monsoon = PunePilotSeed.BRAND_MONSOON_MILL
    private val ghee = PunePilotSeed.BRAND_LITTLE_GHEE_FARM

    private fun rupees(value: Long) = Money.ofRupees(value)

    val skus =
        listOf(
            SeedSku(saffron, "Roasted Makhana, Peri Peri", "90 g", rupees(199), rupees(179), 90, 12, "8900000000011"),
            SeedSku(saffron, "Roasted Makhana, Himalayan Salt", "90 g", rupees(199), rupees(179), 90, 12, "8900000000012"),
            SeedSku(saffron, "Baked Bajra Puffs", "120 g", rupees(149), rupees(139), 120, 12, "8900000000013"),
            SeedSku(saffron, "Jaggery Peanut Chikki", "200 g", rupees(180), rupees(160), 200, 12, "8900000000014"),
            SeedSku(saffron, "Ragi Thins, Masala", "150 g", rupees(165), rupees(150), 150, 12, "8900000000015"),
            SeedSku(saffron, "Kokum Candy", "100 g", rupees(120), rupees(110), 100, 18, "8900000000016"),
            SeedSku(saffron, "Saffron Hearth Snack Box", "6 x 90 g", rupees(999), rupees(899), 600, 12, "8900000000017"),
            SeedSku(monsoon, "Stone-ground Jowar Atta", "1 kg", rupees(140), rupees(130), 1000, 12, "8900000000021"),
            SeedSku(monsoon, "Foxtail Millet", "500 g", rupees(160), rupees(150), 500, 12, "8900000000022"),
            SeedSku(monsoon, "Little Millet", "500 g", rupees(170), rupees(155), 500, 12, "8900000000023"),
            SeedSku(monsoon, "Ragi Flour", "1 kg", rupees(150), rupees(140), 1000, 12, "8900000000024"),
            SeedSku(monsoon, "Multigrain Thalipeeth Bhajani", "500 g", rupees(220), rupees(199), 500, 12, "8900000000025"),
            SeedSku(monsoon, "Kodo Millet Poha", "400 g", rupees(130), rupees(120), 400, 12, "8900000000026"),
            SeedSku(monsoon, "Millet Starter Pack", "4 x 500 g", rupees(640), rupees(575), 2000, 12, "8900000000027"),
            SeedSku(ghee, "A2 Cow Ghee", "500 ml", rupees(1200), rupees(1099), 460, 12, "8900000000031"),
            SeedSku(ghee, "A2 Cow Ghee", "1 litre", rupees(2300), rupees(2099), 920, 12, "8900000000032"),
            SeedSku(ghee, "Buffalo Ghee", "500 ml", rupees(850), rupees(799), 460, 12, "8900000000033"),
            SeedSku(ghee, "Turmeric Ghee", "200 ml", rupees(450), rupees(420), 185, 12, "8900000000034"),
            SeedSku(ghee, "Jaggery Powder", "500 g", rupees(140), rupees(130), 500, 12, "8900000000035"),
            SeedSku(ghee, "Cold-pressed Groundnut Oil", "1 litre", rupees(420), rupees(389), 910, 12, "8900000000036"),
        )
}
