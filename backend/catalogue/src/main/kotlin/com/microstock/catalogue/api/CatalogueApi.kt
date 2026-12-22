// Public interface of the catalogue module (module 2) for other modules (inventory, orders,
// Shopify integration). Rules: CAT-02 (only verified brands sell), CAT-05 (plan in force).

package com.microstock.catalogue.api

import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import java.time.Instant
import java.time.LocalDate

/** What other modules may ask the catalogue. */
interface CatalogueApi {
    /** A brand's public facts, or null if there is no such brand. */
    fun brand(id: BrandId): BrandSummary?

    /** One SKU, or null. */
    fun sku(id: SkuId): SkuSummary?

    /** Every SKU of one brand (any status), by name. CAT-03 / IDN-03: never another brand's. */
    fun skusOfBrand(brandId: BrandId): List<SkuSummary>

    /**
     * The Storefront of a verified brand by its store address, or null (unknown or not verified: CAT-02).
     * Orders uses it to price carts with the brand's delivery-fee policy (CAT-04).
     */
    fun storefrontBySlug(slug: String): StorefrontSummary?

    /** The Storefront facts of [brandId] (any status), or null if there is no such brand. */
    fun storefront(brandId: BrandId): StorefrontSummary?

    /** Every brand of [cityId] that was ever verified (also suspended ones), for billing (PAY-03, PAY-04). */
    fun billableBrands(cityId: CityId): List<BrandBillingFacts>

    /** The billing facts of one brand, or null if it is unknown or was never verified. */
    fun billingFacts(brandId: BrandId): BrandBillingFacts?
}

/**
 * What payments needs to bill and pay a brand.
 *
 * @property verifiedAt when ops approved the brand (CAT-02): plan billing starts here (PAY-03)
 * @property bankAccountLast4 only the last digits; the full number stays encrypted in catalogue
 */
data class BrandBillingFacts(
    val id: BrandId,
    val cityId: CityId,
    val displayName: String,
    val legalName: String,
    val gstin: String?,
    val bankIfsc: String?,
    val bankAccountLast4: String?,
    val plan: BrandPlan,
    val status: BrandStatus,
    val verifiedAt: Instant,
)

/**
 * A brand's Storefront as other modules see it.
 *
 * @property deliveryFeePolicy CAT-04: `PASS_TO_CUSTOMER`, `ABSORB` or `ABSORB_ABOVE`
 * @property absorbAbove the order value from which the brand pays delivery, for `ABSORB_ABOVE` only
 * @property logoUrl path of the logo image on the backend, if uploaded
 */
data class StorefrontSummary(
    val brandId: BrandId,
    val cityId: CityId,
    val slug: String,
    val displayName: String,
    val status: BrandStatus,
    val deliveryFeePolicy: String,
    val absorbAbove: Money?,
    val logoUrl: String?,
)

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
