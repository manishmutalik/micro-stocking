// Flow 2 (map SKUs): reads the store's variants and matches each to one of the brand's verified SKUs.
// Unmatched variants are ignored and listed for the brand. Module: integration-shopify (module 9).
// Rules: CAT-03 / IDN-03 (only the brand's own SKUs), SHP-03.

package com.microstock.shopify.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuStatus
import com.microstock.catalogue.api.SkuSummary
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.SkuId
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.JdbcSync
import com.microstock.shopify.infrastructure.LogKind
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.ShopStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

/** Result of reading the store's products. */
data class ProductSyncResult(
    val variants: Int,
    val mapped: Int,
    val newlyMatched: Int,
)

/** Reads variants and keeps the variant→SKU map. */
@Component
class ProductSync(
    private val shops: JdbcShops,
    private val sync: JdbcSync,
    private val catalogue: CatalogueApi,
    private val admin: ShopifyAdmin,
    private val accessor: ShopAccessor,
    private val tasks: SyncQueue,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Reads the store's variants and matches unmapped ones to the brand's active SKUs whose barcode equals
     * the variant's barcode or SKU field. Mappings the brand made by hand are kept.
     *
     * @throws ShopifyCallFailed if Shopify can't be read
     */
    fun sync(shop: ShopRow): ProductSyncResult {
        val brandId = shop.brandId ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Connect the store to a brand first.")
        val access = accessor.access(shop) ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Please install the app again.")
        val remote = admin.variants(access)
        shops.replaceVariants(shop.id, shop.cityId, remote)
        val byBarcode = catalogue.skusOfBrand(brandId).filter { it.status == SkuStatus.ACTIVE }.associateBy { it.barcode.trim() }
        var matched = 0
        shops.variants(shop.id).filter { it.skuId == null }.forEach { variant ->
            val match =
                variant.barcode
                    ?.trim()
                    ?.let(byBarcode::get)
                    ?.let { it to "BARCODE" }
                    ?: variant.sku
                        ?.trim()
                        ?.let(byBarcode::get)
                        ?.let { it to "SKU_CODE" }
            if (match != null) {
                shops.setMapping(shop.id, shop.cityId, variant.variantGid, match.first.id, match.second)
                matched++
            }
        }
        val all = shops.variants(shop.id)
        val result = ProductSyncResult(all.size, all.count { it.skuId != null }, matched)
        sync.log(
            shop.id,
            shop.cityId,
            LogKind.PRODUCTS,
            true,
            "Read ${result.variants} variants: ${result.mapped} matched to your products" +
                (if (result.newlyMatched > 0) " (${result.newlyMatched} matched by barcode just now)" else ""),
        )
        shop.cityId?.let { tasks.enqueueStockPush(shop, it, Instant.now(clock)) }
        return result
    }

    /** [sync], logging instead of failing when Shopify can't be read (the brand can retry from the portal). */
    fun syncQuietly(shop: ShopRow) {
        try {
            sync(shop)
        } catch (e: ShopifyCallFailed) {
            log.warn("Could not read products of {}: {}", shop.shopDomain, e.message)
            sync.log(shop.id, shop.cityId, LogKind.PRODUCTS, false, "Couldn't read your Shopify products: ${e.message}")
        }
    }

    /**
     * Maps [variantGid] to [skuId], or removes its mapping when [skuId] is null. CAT-03: only the brand's
     * own active SKUs. The stock figure for the variant is pushed straight after.
     */
    @Suppress("ThrowsCount") // one plain-language refusal per rule
    fun map(
        shop: ShopRow,
        variantGid: String,
        skuId: SkuId?,
    ) {
        val brandId = shop.brandId ?: throw DomainException(ShopifyErrors.NOT_CONNECTED, "Connect the store to a brand first.")
        if (shop.status != ShopStatus.ACTIVE) throw DomainException(ShopifyErrors.NOT_CONNECTED, "This store isn't connected.")
        val variant =
            shops.variants(shop.id).firstOrNull { it.variantGid == variantGid } ?: throw NotFoundException("Shopify variant", variantGid)
        if (skuId == null) {
            shops.clearMapping(shop.id, variantGid)
        } else {
            val sku: SkuSummary =
                catalogue.sku(skuId)?.takeIf { it.brandId == brandId } ?: throw NotFoundException("SKU", skuId)
            if (sku.status != SkuStatus.ACTIVE) throw ValidationException("${sku.name} isn't an active product, so it can't be matched.")
            shops.setMapping(shop.id, shop.cityId, variantGid, sku.id, "BRAND")
        }
        val label = listOfNotNull(variant.productTitle, variant.variantTitle).joinToString(" · ")
        sync.log(shop.id, shop.cityId, LogKind.SETTINGS, true, if (skuId == null) "Unmatched $label" else "Matched $label")
        shop.cityId?.let { tasks.enqueueStockPush(shop, it, Instant.now(clock)) }
    }
}
