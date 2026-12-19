// Demo Storefronts for the two seed Storefront brands: logo, banner, story, theme, delivery-fee
// policy, product photos and descriptions. Module: catalogue (module 2). Rules: CAT-04, CAT-06, STF-06.

package com.microstock.catalogue.infrastructure.seed

import com.microstock.catalogue.domain.ApprovedFont
import com.microstock.catalogue.domain.BrandThemeDeriver
import com.microstock.catalogue.infrastructure.FileSystemObjectStorage
import com.microstock.catalogue.infrastructure.JdbcStorefront
import com.microstock.catalogue.infrastructure.StorefrontRow
import com.microstock.catalogue.infrastructure.ThemeRow
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SeedContributor
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Seeds what a customer sees on the two seed Storefronts. Images are bundled in the jar
 * (`seed-images/`, keys under [FileSystemObjectStorage.SEED_PREFIX]) so they survive restarts on
 * hosts without a disk. Only fills what is still empty, so a brand's own edits are never overwritten.
 */
@Component
class StorefrontSeed(
    private val jdbc: JdbcClient,
    private val storefront: JdbcStorefront,
) : SeedContributor {
    override val module = "catalogue-storefront"
    override val order = 31

    private val themes = BrandThemeDeriver()

    @Transactional
    override fun seed() {
        StorefrontSeedData.stores.forEach(::seedStore)
        StorefrontSeedData.products.forEach(::seedProduct)
    }

    override fun counts(): Map<String, Long> =
        mapOf(
            "storefronts" to jdbc.sql("SELECT count(*) FROM storefront_settings").query(Long::class.java).single(),
            "skuImages" to jdbc.sql("SELECT count(*) FROM sku_images").query(Long::class.java).single(),
        )

    private fun seedStore(store: StorefrontSeedData.SeedStore) {
        val current = storefront.find(store.brandId)
        val themeVersion =
            current?.themeVersion ?: run {
                val derived = themes.derive(store.primary, store.accent, store.font)
                storefront.addTheme(
                    store.brandId,
                    PunePilotSeed.CITY_PUNE,
                    ThemeRow(
                        0,
                        derived.primary.fill.hex,
                        derived.accent.fill.hex,
                        derived.font.name,
                        derived.tokens,
                        derived.fellBackToDefault,
                        derived.notes,
                    ),
                )
            }
        val base =
            current ?: StorefrontRow(
                store.brandId,
                PunePilotSeed.CITY_PUNE,
                null,
                null,
                null,
                store.deliveryFeePolicy,
                store.absorbAbove?.paise,
                null,
                null,
            )
        storefront.save(
            base.copy(
                logoKey = base.logoKey ?: seedKey(store.logo),
                bannerKey = base.bannerKey ?: seedKey(store.banner),
                story = base.story ?: store.story,
                themeVersion = themeVersion,
            ),
        )
    }

    private fun seedProduct(product: StorefrontSeedData.SeedProduct) {
        val skuId = UUID.nameUUIDFromBytes("sku:${product.barcode}".toByteArray())
        jdbc
            .sql("UPDATE skus SET description = :description WHERE id = :id AND description IS NULL")
            .param("id", skuId)
            .param("description", product.description)
            .update()
        jdbc
            .sql(
                """
                INSERT INTO sku_images (id, city_id, sku_id, storage_key, content_type, position)
                SELECT :id, :cityId, :sku, :key, 'image/webp', 0
                WHERE EXISTS (SELECT 1 FROM skus WHERE id = :sku)
                  AND NOT EXISTS (SELECT 1 FROM sku_images WHERE sku_id = :sku)
                """.trimIndent(),
            ).param("id", UUID.nameUUIDFromBytes("sku-image:${product.barcode}".toByteArray()))
            .param("cityId", PunePilotSeed.CITY_PUNE.value)
            .param("sku", skuId)
            .param("key", seedKey(product.image))
            .update()
    }

    private fun seedKey(file: String) = "${FileSystemObjectStorage.SEED_PREFIX}$file.webp"
}

/** The seed Storefront content. All brands and products are fictional. */
@Suppress("MaxLineLength") // one product description per line reads best
internal object StorefrontSeedData {
    data class SeedStore(
        val brandId: BrandId,
        val story: String,
        val primary: String,
        val accent: String,
        val font: ApprovedFont,
        val deliveryFeePolicy: String,
        val absorbAbove: Money?,
        val logo: String,
        val banner: String,
    )

    data class SeedProduct(
        val barcode: String,
        val image: String,
        val description: String,
    )

    val stores =
        listOf(
            SeedStore(
                PunePilotSeed.BRAND_SAFFRON_HEARTH,
                "Roasted, never fried. Small-batch snacks from our Kothrud kitchen, made with jaggery, millets and spices we would serve at home.",
                "#9A3D17",
                "#F7E6C8",
                ApprovedFont.FRAUNCES,
                // CAT-04: free delivery from ₹750, so the cart shows the "free delivery above" note.
                "ABSORB_ABOVE",
                Money.ofRupees(750),
                "saffron-hearth-logo",
                "saffron-hearth-banner",
            ),
            SeedStore(
                PunePilotSeed.BRAND_MONSOON_MILL,
                "Stone-ground millets and flours from Maharashtra farms, milled in small lots so they reach your kitchen fresh.",
                "#2F6B4F",
                "#EDE4CC",
                ApprovedFont.LORA,
                "PASS_TO_CUSTOMER",
                null,
                "monsoon-mill-logo",
                "monsoon-mill-banner",
            ),
        )

    val products =
        listOf(
            SeedProduct(
                "8900000000011",
                "sh-makhana-peri-peri",
                "Crunchy fox nuts slow-roasted in cold-pressed oil and tossed in a smoky peri peri blend. Light, high in protein and properly spicy.",
            ),
            SeedProduct(
                "8900000000012",
                "sh-makhana-salt",
                "Our classic: whole makhana roasted until crisp with a pinch of pink Himalayan salt. A clean, simple tea-time snack.",
            ),
            SeedProduct(
                "8900000000013",
                "sh-bajra-puffs",
                "Airy pearl-millet puffs, baked not fried, with a gentle chaat masala finish. Kids love them in tiffin boxes.",
            ),
            SeedProduct(
                "8900000000014",
                "sh-chikki",
                "Roasted peanuts set in golden Kolhapuri jaggery, cut into thin bars. No refined sugar, no preservatives.",
            ),
            SeedProduct(
                "8900000000015",
                "sh-ragi-thins",
                "Wafer-thin finger-millet crackers with cumin, ajwain and red chilli. Great with chutney or on their own.",
            ),
            SeedProduct(
                "8900000000016",
                "sh-kokum-candy",
                "Tangy-sweet Konkan kokum, slow-cooked with jaggery into soft chewy bites. A cooling after-meal treat.",
            ),
            SeedProduct(
                "8900000000017",
                "sh-snack-box",
                "Six of our bestsellers in one gift box: both makhanas, bajra puffs, ragi thins, chikki and kokum candy.",
            ),
            SeedProduct(
                "8900000000021",
                "mm-jowar-atta",
                "Whole sorghum stone-ground at low speed to keep its nutty flavour. Makes soft bhakri and rotis; naturally gluten-free.",
            ),
            SeedProduct(
                "8900000000022",
                "mm-foxtail",
                "Cleaned, de-stoned foxtail millet (kangni). Cooks like rice in 15 minutes; perfect for khichdi and pulao.",
            ),
            SeedProduct(
                "8900000000023",
                "mm-little-millet",
                "Tiny, quick-cooking little millet (sama). A light swap for rice, and a fasting-day favourite.",
            ),
            SeedProduct(
                "8900000000024",
                "mm-ragi-flour",
                "Sprouted and stone-ground finger millet. Rich in calcium; use it for dosa, porridge, laddoos and baking.",
            ),
            SeedProduct(
                "8900000000025",
                "mm-bhajani",
                "A traditional roasted blend of jowar, bajra, rice, chana and urad with coriander and cumin. Just add onion, water and pat.",
            ),
            SeedProduct(
                "8900000000026",
                "mm-kodo-poha",
                "Flattened kodo millet that softens in a minute. Make your usual kanda poha, with more fibre and a lovely bite.",
            ),
            SeedProduct(
                "8900000000027",
                "mm-starter-pack",
                "Four 500 g packs to start your millet week: foxtail, little millet, kodo poha and thalipeeth bhajani.",
            ),
        )
}
