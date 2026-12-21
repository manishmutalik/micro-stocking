// Sellable stock by stockist and area, and low-stock alerts. Module: inventory (module 3).
// Rules: INV-06 (one pool per SKU per stockist; available = on hand - reserved), INV-07 (short-dated units
// don't count), IDN-02 (only verified, active stockists sell).

package com.microstock.inventory.application

import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.LowStock
import com.microstock.inventory.domain.Allocation
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.JdbcLowStockAlerts
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Component

/** Computes sellable units from the ledger totals (never from a cache: BRP-03). */
@Component
class StockLevels(
    private val ledger: JdbcLedger,
    private val context: InventoryContext,
    private val areas: AreaLocator,
) {
    /** INV-06 / INV-07: sellable units of [skuId] at one stockist; zero if the stockist may not sell (IDN-02). */
    fun atStockist(
        skuId: SkuId,
        stockistId: StockistId,
    ): Int {
        val stockist = context.stockist(stockistId) ?: return 0
        if (context.assignableStockists(stockist.cityId).none { it.id == stockistId }) return 0
        val batches = ledger.forSku(skuId, stockistId)
        return Allocation.sellableUnits(
            batches.map { it.stock() },
            context.today(stockist.cityId),
            context.minDaysAtDispatch(stockist.cityId),
        )
    }

    /** INV-06 / INV-07: sellable units of [skuId] across the verified stockists of one area. */
    fun inArea(
        skuId: SkuId,
        areaId: AreaId,
    ): Int {
        val area = areas.area(areaId) ?: return 0
        val today = context.today(area.cityId)
        val minDays = context.minDaysAtDispatch(area.cityId)
        val stockists =
            context
                .assignableStockists(area.cityId)
                .filter { it.areaId == areaId }
                .map { it.id }
                .toSet()
        val batches = ledger.forSku(skuId).filter { it.stockistId in stockists }
        return Allocation.sellableUnits(batches.map { it.stock() }, today, minDays)
    }

    /** INV-06 / INV-07: sellable units of [skuId] across every verified stockist of one city. */
    fun inCity(
        skuId: SkuId,
        cityId: CityId,
    ): Int {
        val today = context.today(cityId)
        val minDays = context.minDaysAtDispatch(cityId)
        val stockists = context.assignableStockists(cityId).map { it.id }.toSet()
        val batches = ledger.forSku(skuId).filter { it.stockistId in stockists }
        return Allocation.sellableUnits(batches.map { it.stock() }, today, minDays)
    }
}

/**
 * Raises `LowStock` once when a SKU's sellable units in an area drop under `inventory.lowStockUnits`
 * (Business settings), and clears the alert when stock is back, so brands get one alert per dip.
 */
@Component
class LowStockMonitor(
    private val levels: StockLevels,
    private val context: InventoryContext,
    private val settings: SettingsService,
    private val outbox: EventOutbox,
    private val alerts: JdbcLowStockAlerts,
) {
    /** Re-checks [skuId] in the area of [stockistId] after its stock changed. */
    fun evaluate(
        skuId: SkuId,
        stockistId: StockistId,
    ) {
        val stockist = context.stockist(stockistId) ?: return
        val threshold = settings.numberOrNull(SettingKey.INVENTORY_LOW_STOCK_UNITS, stockist.cityId) ?: return
        val sellable = levels.inArea(skuId, stockist.areaId)
        if (sellable >= threshold) return alerts.clear(skuId, stockist.areaId)
        if (alerts.raise(skuId, stockist.areaId, stockist.cityId)) {
            val brandId = context.sku(skuId).brandId
            outbox.append(INVENTORY_MODULE, LowStock(skuId, brandId, stockist.areaId, sellable, threshold, stockist.cityId))
        }
    }

    /** The threshold in force for a city, or null while unset. */
    fun threshold(cityId: CityId): Int? = settings.numberOrNull(SettingKey.INVENTORY_LOW_STOCK_UNITS, cityId)
}
