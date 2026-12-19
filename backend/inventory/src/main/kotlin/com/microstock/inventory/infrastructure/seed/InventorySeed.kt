// Local seed data for the inventory module: stock of the seed brands' SKUs at the three Baner
// stockists, one short-dated batch, a few SKUs running low, and one delivery waiting to be received
// by Asha Deshpande (the stockist app's receive demo). Rules: INV-01, INV-02, INV-07.

package com.microstock.inventory.infrastructure.seed

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuSummary
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.infrastructure.CartonRow
import com.microstock.inventory.infrastructure.CartonStatus
import com.microstock.inventory.infrastructure.JdbcInboundNotes
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.inventory.infrastructure.NoteRow
import com.microstock.inventory.infrastructure.NoteStatus
import com.microstock.inventory.infrastructure.PhotoStorage
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.seed.PunePilotSeed
import com.microstock.shared.api.seed.SampleDocument
import com.microstock.shared.api.seed.SeedContributor
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Seeds stock through the ledger (INV-01: INBOUND movements with a sample shelf photo). */
@Component
class InventorySeed(
    private val jdbc: JdbcClient,
    private val ledger: JdbcLedger,
    private val notes: JdbcInboundNotes,
    private val catalogue: CatalogueApi,
    private val photos: PhotoStorage,
    private val settings: SettingsService,
    private val clock: Clock,
) : SeedContributor {
    override val module = "inventory"
    override val order = 40

    private val stockists = listOf(PunePilotSeed.STOCKIST_1, PunePilotSeed.STOCKIST_2, PunePilotSeed.STOCKIST_3)
    private val brands = listOf(PunePilotSeed.BRAND_SAFFRON_HEARTH, PunePilotSeed.BRAND_MONSOON_MILL, PunePilotSeed.BRAND_LITTLE_GHEE_FARM)

    @Transactional
    override fun seed() {
        val already = jdbc.sql("SELECT count(*) FROM stock_batches WHERE batch_number LIKE 'SEED-%'").query(Long::class.java).single()
        if (already > 0) return
        photos.put(PHOTO_KEY, SampleDocument.png("Shelf photo", "Seed stock"))
        val today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata")))
        // INV-02: seed stock must have been receivable, so expiries start at the inbound minimum plus a month.
        val goodExpiry = today.plusMonths(settings.number(SettingKey.SHELF_LIFE_MIN_MONTHS_AT_INBOUND).toLong() + 1)
        val skus = brands.flatMap { catalogue.skusOfBrand(it) }.sortedBy { it.barcode }
        skus.forEachIndexed { i, sku -> seedSku(sku, i, goodExpiry) }
        // INV-07: one batch that is now too close to expiry to sell, so the brand portal shows the flag.
        skus.firstOrNull()?.let { stock(it, PunePilotSeed.STOCKIST_3, "SEED-OLD-1", today.plusDays(SHORT_DATED_DAYS), SHORT_DATED_UNITS) }
        seedExpectedDelivery(skus.filter { it.brandId == PunePilotSeed.BRAND_SAFFRON_HEARTH }, goodExpiry)
    }

    override fun counts(): Map<String, Long> =
        mapOf("stockBatches" to jdbc.sql("SELECT count(*) FROM stock_batches WHERE on_hand > 0").query(Long::class.java).single())

    // Every SKU at two of the three stockists; every fifth SKU kept low so low-stock alerts show.
    private fun seedSku(
        sku: SkuSummary,
        index: Int,
        expiry: LocalDate,
    ) {
        val low = index % LOW_EVERY == 0
        listOf(stockists[index % stockists.size], stockists[(index + 1) % stockists.size]).forEachIndexed { j, stockist ->
            val units = if (low) LOW_UNITS else BASE_UNITS + (index * UNIT_STEP + j * UNIT_STEP) % BASE_UNITS
            stock(sku, stockist, "SEED-${sku.barcode.takeLast(BATCH_DIGITS)}", expiry.plusDays(j.toLong()), units)
        }
    }

    private fun stock(
        sku: SkuSummary,
        stockist: StockistId,
        batch: String,
        expiry: LocalDate,
        units: Int,
    ) {
        val row = ledger.findOrCreate(sku.cityId, sku.brandId, sku.id, stockist, batch, expiry)
        ledger.append(NewMovement(row, MovementType.INBOUND, units, 0, "Seed stock", "seed", PHOTO_KEY, "Seed", null))
    }

    // A Saffron Hearth delivery of three cartons for Asha Deshpande, waiting in her receive screen.
    private fun seedExpectedDelivery(
        skus: List<SkuSummary>,
        expiry: LocalDate,
    ) {
        if (skus.size < DELIVERY_CARTONS) return
        val noteId = UUID.fromString("00000000-0000-7000-8000-000000000401")
        val note =
            NoteRow(
                noteId,
                PunePilotSeed.CITY_PUNE,
                PunePilotSeed.BRAND_SAFFRON_HEARTH,
                PunePilotSeed.STOCKIST_1,
                NoteStatus.EXPECTED,
                "seed",
                null,
                null,
                clock.instant(),
            )
        val cartons =
            (0 until DELIVERY_CARTONS).map { i ->
                CartonRow(
                    UUID.fromString("00000000-0000-7000-8000-00000000041$i"),
                    noteId,
                    skus[i].id,
                    "MS-SEED000$i",
                    i,
                    CARTON_UNITS,
                    "SH-2612-$i",
                    expiry,
                    CartonStatus.EXPECTED,
                )
            }
        notes.insert(note, cartons)
    }

    private companion object {
        const val PHOTO_KEY = "seed/shelf.png"
        const val LOW_EVERY = 5
        const val LOW_UNITS = 3
        const val BASE_UNITS = 24
        const val UNIT_STEP = 7
        const val BATCH_DIGITS = 4
        const val SHORT_DATED_DAYS = 30L
        const val SHORT_DATED_UNITS = 6
        const val DELIVERY_CARTONS = 3
        const val CARTON_UNITS = 12
    }
}
