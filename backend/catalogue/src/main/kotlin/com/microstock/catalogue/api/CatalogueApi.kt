// Public interface of the catalogue module (module 2) for other modules (inventory, orders,
// Shopify integration). Rules: CAT-02 (only verified brands sell), CAT-05 (plan in force).

package com.microstock.catalogue.api

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import java.time.LocalDate

/** What other modules may ask the catalogue. */
interface CatalogueApi {
    /** A brand's public facts, or null if there is no such brand. */
    fun brand(id: BrandId): BrandSummary?

    /** One SKU, or null. */
    fun sku(id: SkuId): SkuSummary?

    /** Every SKU of one brand (any status), by name. CAT-03 / IDN-03: never another brand's. */
    fun skusOfBrand(brandId: BrandId): List<SkuSummary>
}

/** The two plans a brand can be on. */
enum class BrandPlan { FULFIL, STOREFRONT }

/** Brand status. CAT-02: only `VERIFIED` brands appear on the Storefront. */
enum class BrandStatus { PENDING, VERIFIED, REJECTED, SUSPENDED }

/** SKU status. `INACTIVE` SKUs are hidden from the Storefront and can't be ordered. */
enum class SkuStatus { ACTIVE, REJECTED, INACTIVE }

/**
 * A brand as other modules see it.
 *
 * @property pendingPlan CAT-05: a plan that starts on [pendingPlanFrom] (first day of the next billing month)
 */
data class BrandSummary(
    val id: BrandId,
    val cityId: CityId,
    val displayName: String,
    val slug: String,
    val plan: BrandPlan,
    val status: BrandStatus,
    val pendingPlan: BrandPlan?,
    val pendingPlanFrom: LocalDate?,
)

/** A SKU as other modules see it. Money is integer paise (PAY-01). */
data class SkuSummary(
    val id: SkuId,
    val brandId: BrandId,
    val cityId: CityId,
    val name: String,
    val packSize: String,
    val mrp: Money,
    val sellingPrice: Money,
    val shelfLifeMonths: Int,
    val barcode: String,
    val status: SkuStatus,
)

/**
 * The three brand verification checks of CAT-02.
 *
 * @property label plain-English name shown in the apps
 */
enum class BrandCheck(
    val label: String,
) {
    GST_REGISTRATION("GST registration"),
    FSSAI_LICENCE("FSSAI licence"),
    BANK_ACCOUNT("Bank account"),
}
