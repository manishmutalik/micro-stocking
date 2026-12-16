// Which products the network accepts. Module: catalogue (module 2). Rules: CAT-01, BRP-04.

package com.microstock.catalogue.domain

import com.microstock.shared.api.money.Money

/** A reason a SKU is refused, written in plain language for the brand portal (BRP-04). */
data class SkuRejection(
    val field: String,
    val message: String,
)

/** The facts about a SKU that decide whether the network can hold it. */
data class SkuCandidate(
    val shelfLifeMonths: Int,
    val coldChain: Boolean,
    val mrp: Money,
    val sellingPrice: Money,
    val weightGrams: Int,
)

/** Checks a SKU against the catalogue rules. */
object SkuRules {
    /**
     * Every reason [sku] can't be listed; empty when it is acceptable.
     *
     * CAT-01: stockists keep stock at home without cold storage, and stock must still have shelf life
     * when it reaches customers, so a SKU is refused if it needs a cold chain or its shelf life is under
     * `shelfLife.minMonthsAtInbound` (Business settings), passed in as [minShelfLifeMonths].
     */
    fun rejections(
        sku: SkuCandidate,
        minShelfLifeMonths: Int,
    ): List<SkuRejection> =
        buildList {
            if (sku.coldChain) {
                add(SkuRejection("coldChain", "Products that need a cold chain can't be stocked: our stockists store at room temperature."))
            }
            if (sku.shelfLifeMonths < minShelfLifeMonths) {
                add(SkuRejection("shelfLifeMonths", "Shelf life must be at least $minShelfLifeMonths months."))
            }
            if (sku.mrp.paise <= 0 || sku.sellingPrice.paise <= 0) add(SkuRejection("sellingPrice", "Prices must be more than zero."))
            if (sku.sellingPrice > sku.mrp) add(SkuRejection("sellingPrice", "Selling price can't be more than the MRP."))
            if (sku.weightGrams <= 0) add(SkuRejection("weightGrams", "Weight must be more than zero."))
        }
}
