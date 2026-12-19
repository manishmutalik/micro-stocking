// The brand portal's stock view: every SKU by area, stockist and batch, with expiry and low-stock flags.
// Module: inventory (module 3). Rules: BRP-01 / IDN-03 (own brand only), BRP-03 (straight from the
// ledger totals, no cache), INV-06, INV-07.

package com.microstock.inventory.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuSummary
import com.microstock.inventory.domain.ShelfLife
import com.microstock.inventory.infrastructure.BatchRow
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * A brand's stock across its city.
 *
 * @property lowStockThreshold `inventory.lowStockUnits`, or null while unset (no low-stock flags then)
 * @property minDaysAtDispatch INV-07: batches with fewer days left can't be sold and should come back
 * @property minMonthsAtInbound INV-02: stock must have this many months left when a stockist receives it
 *   (`shelfLife.minMonthsAtReceiving`)
 * @property minExpiryToReceive INV-02: the earliest expiry date a stockist accepts today
 * @property asOf when the figures were read (BRP-03: always now)
 */
data class BrandStockView(
    val brandId: UUID,
    val asOf: Instant,
    val totalOnHand: Int,
    val stockistCount: Int,
    val lowStockThreshold: Int?,
    val minDaysAtDispatch: Int,
    val minMonthsAtInbound: Int,
    val minExpiryToReceive: LocalDate,
    val areas: List<AreaRef>,
    val skus: List<SkuStockView>,
)

/** An area the brand has stock in. */
data class AreaRef(
    val id: UUID,
    val name: String,
)

/**
 * One SKU's stock.
 *
 * @property lowInAreas names of areas where sellable units are under the low-stock threshold
 */
data class SkuStockView(
    val skuId: UUID,
    val name: String,
    val packSize: String,
    val sellingPricePaise: Long,
    val onHand: Int,
    val reserved: Int,
    val sellable: Int,
    val shortDatedUnits: Int,
    val lowInAreas: List<String>,
    val batches: List<BatchStockView>,
)

/**
 * One batch at one stockist.
 *
 * @property shortDated INV-07: under `shelfLife.minDaysAtDispatch` left; it won't be picked
 */
data class BatchStockView(
    val batchId: UUID,
    val areaId: UUID?,
    val areaName: String?,
    val stockistId: UUID,
    val stockistName: String,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val daysLeft: Long,
    val onHand: Int,
    val reserved: Int,
    val shortDated: Boolean,
)

/** Builds [BrandStockView]. */
@Service
class BrandStockService(
    private val ledger: JdbcLedger,
    private val catalogue: CatalogueApi,
    private val areas: AreaLocator,
    private val context: InventoryContext,
    private val lowStock: LowStockMonitor,
) {
    /** A brand's stock (own brand, or ops). @throws NotFoundException for anyone else (IDN-03) */
    @Transactional(readOnly = true)
    fun stock(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): BrandStockView {
        val brand = catalogue.brand(brandId)?.takeIf { caller.canAccessBrand(brandId) } ?: throw NotFoundException("Brand", brandId)
        val today = context.today(brand.cityId)
        val minDays = context.minDaysAtDispatch(brand.cityId)
        val minMonths = context.minMonthsAtInbound(brand.cityId)
        val threshold = lowStock.threshold(brand.cityId)
        val sellers = context.assignableStockists(brand.cityId).associateBy { it.id }
        val batchesBySku = ledger.forBrand(brandId).groupBy { it.skuId }
        val batchViews = batchesBySku.mapValues { (_, rows) -> rows.map { batchView(it, today, minDays) } }
        val areaRefs =
            sellers.values
                .map { it.areaId }
                .distinct()
                .mapNotNull { id ->
                    areas.area(id)?.let { AreaRef(id.value, it.name) }
                }.sortedBy { it.name }
        val skus = catalogue.skusOfBrand(brandId).map { skuView(it, batchViews[it.id].orEmpty(), areaRefs, sellers.keys, threshold) }
        val rows = batchesBySku.values.flatten()
        return BrandStockView(
            brandId.value,
            context.now(),
            rows.sumOf { it.onHand },
            rows.map { it.stockistId }.distinct().size,
            threshold,
            minDays,
            minMonths,
            ShelfLife.minExpiryAtInbound(today, minMonths),
            areaRefs,
            skus,
        )
    }

    // INV-06 / INV-07 / IDN-02: sellable = on hand - reserved, not short-dated, at a stockist who may sell.
    private fun skuView(
        sku: SkuSummary,
        batches: List<BatchStockView>,
        areaRefs: List<AreaRef>,
        sellers: Set<StockistId>,
        threshold: Int?,
    ): SkuStockView {
        val sellableByArea =
            areaRefs.associate { area ->
                val selling = batches.filter { it.areaId == area.id && !it.shortDated && StockistId(it.stockistId) in sellers }
                area.name to selling.sumOf { (it.onHand - it.reserved).coerceAtLeast(0) }
            }
        val lowIn =
            if (threshold == null ||
                batches.isEmpty()
            ) {
                emptyList()
            } else {
                sellableByArea.filterValues { it < threshold }.keys.toList()
            }
        return SkuStockView(
            sku.id.value,
            sku.name,
            sku.packSize,
            sku.sellingPrice.paise,
            batches.sumOf { it.onHand },
            batches.sumOf { it.reserved },
            sellableByArea.values.sum(),
            batches.filter { it.shortDated }.sumOf { it.onHand },
            lowIn,
            batches.sortedWith(compareBy({ it.areaName }, { it.stockistName }, { it.expiryDate })),
        )
    }

    private fun batchView(
        row: BatchRow,
        today: LocalDate,
        minDays: Int,
    ): BatchStockView {
        val stockist = context.stockist(row.stockistId)
        val area = stockist?.let { areas.area(it.areaId) }
        return BatchStockView(
            row.id.value,
            area?.id?.value,
            area?.name,
            row.stockistId.value,
            stockist?.displayName ?: "",
            row.batchNumber,
            row.expiryDate,
            ShelfLife.daysLeft(row.expiryDate, today),
            row.onHand,
            row.reserved,
            !ShelfLife.sellable(row.expiryDate, today, minDays),
        )
    }
}
