// The two plans and their current prices, for brand sign-up (B2) and billing.
// Module: catalogue (module 2). Prices come from Business settings, never code.

package com.microstock.catalogue.application

import com.microstock.catalogue.api.BrandBillingFacts
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.BrandSummary
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuSummary
import com.microstock.catalogue.api.StorefrontSummary
import com.microstock.catalogue.infrastructure.BrandRow
import com.microstock.catalogue.infrastructure.JdbcBrands
import com.microstock.catalogue.infrastructure.JdbcSkus
import com.microstock.catalogue.infrastructure.JdbcStorefront
import com.microstock.catalogue.infrastructure.SkuRow
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service

/**
 * One plan's prices. Money in paise, percentages in basis points.
 *
 * @property perOrderFeePaise `plan.storefront.pickFee` or `plan.fulfil.fulfilmentFee`
 * @property firstMonthFree PAY-03: Storefront brands get the first month free
 */
data class PlanView(
    val plan: BrandPlan,
    val monthlyFeePaise: Long,
    val commissionBps: Int,
    val perOrderFeePaise: Long,
    val deliveryFeePerOrderPaise: Long,
    val firstMonthFree: Boolean,
)

/** Reads plan prices from Business settings. */
@Service
class PlanCatalogue(
    private val settings: SettingsService,
) {
    /** Both plans with the prices in force for [cityId] (city overrides win). */
    fun plans(cityId: CityId?): List<PlanView> {
        val delivery = settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, cityId).paise
        return listOf(
            PlanView(
                BrandPlan.STOREFRONT,
                settings.money(SettingKey.PLAN_STOREFRONT_MONTHLY_FEE, cityId).paise,
                settings.percent(SettingKey.PLAN_STOREFRONT_COMMISSION_PCT, cityId).value,
                settings.money(SettingKey.PLAN_STOREFRONT_PICK_FEE, cityId).paise,
                delivery,
                firstMonthFree = true,
            ),
            PlanView(
                BrandPlan.FULFIL,
                settings.money(SettingKey.PLAN_FULFIL_MONTHLY_FEE, cityId).paise,
                settings.percent(SettingKey.PLAN_FULFIL_COMMISSION_PCT, cityId).value,
                settings.money(SettingKey.PLAN_FULFIL_FULFILMENT_FEE, cityId).paise,
                delivery,
                firstMonthFree = false,
            ),
        )
    }
}

/** Implementation of [CatalogueApi] for other modules. */
@Service
class CatalogueFacade(
    private val brands: JdbcBrands,
    private val skus: JdbcSkus,
    private val storefronts: JdbcStorefront,
) : CatalogueApi {
    override fun storefrontBySlug(slug: String): StorefrontSummary? =
        brands
            .findBySlug(slug.lowercase())
            ?.takeIf { it.status == BrandStatus.VERIFIED }
            ?.let { storefront(it.id) }

    override fun storefront(brandId: BrandId): StorefrontSummary? {
        val brand = brands.find(brandId) ?: return null
        val row = storefronts.find(brandId)
        return StorefrontSummary(
            brand.id,
            brand.cityId,
            brand.slug,
            brand.displayName,
            brand.status,
            row?.deliveryFeePolicy ?: "PASS_TO_CUSTOMER",
            row?.absorbAbovePaise?.let(::Money),
            row?.logoKey?.let(SkuService::imageUrl),
        )
    }

    override fun brand(id: BrandId): BrandSummary? =
        brands
            .find(
                id,
            )?.let { BrandSummary(it.id, it.cityId, it.displayName, it.slug, it.plan, it.status, it.pendingPlan, it.pendingPlanFrom) }

    override fun billableBrands(cityId: CityId): List<BrandBillingFacts> =
        brands
            .listByStatus(listOf(BrandStatus.VERIFIED, BrandStatus.SUSPENDED))
            .filter { it.cityId == cityId }
            .map(::billing)

    override fun billingFacts(brandId: BrandId): BrandBillingFacts? =
        brands.find(brandId)?.takeIf { it.status in setOf(BrandStatus.VERIFIED, BrandStatus.SUSPENDED) }?.let(::billing)

    private fun billing(it: BrandRow) =
        BrandBillingFacts(
            it.id,
            it.cityId,
            it.displayName,
            it.legalName,
            it.gstin,
            it.bankIfsc,
            it.bankAccountLast4,
            it.plan,
            it.status,
            it.verifiedAt ?: it.submittedAt,
        )

    override fun sku(id: SkuId): SkuSummary? = skus.find(id)?.let(::summary)

    override fun skusOfBrand(brandId: BrandId): List<SkuSummary> = skus.listForBrand(brandId).map(::summary)

    private fun summary(it: SkuRow) =
        SkuSummary(
            it.id,
            it.brandId,
            it.cityId,
            it.name,
            it.packSize,
            it.mrp,
            it.sellingPrice,
            it.shelfLifeMonths,
            it.barcode,
            it.status,
        )
}
