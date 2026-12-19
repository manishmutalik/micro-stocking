// Storefront page settings, brand themes and the public brand page.
// Module: catalogue (module 2). Rules: CAT-02, CAT-03, CAT-04, CAT-06, CAT-07, IDN-03.

package com.microstock.catalogue.application

import com.microstock.catalogue.api.BrandStatus
import com.microstock.catalogue.api.SkuStatus
import com.microstock.catalogue.domain.ApprovedFont
import com.microstock.catalogue.domain.BrandFormats
import com.microstock.catalogue.domain.BrandThemeDeriver
import com.microstock.catalogue.domain.DeliveryFeePolicy
import com.microstock.catalogue.domain.DerivedTheme
import com.microstock.catalogue.infrastructure.BrandRow
import com.microstock.catalogue.infrastructure.JdbcBrands
import com.microstock.catalogue.infrastructure.JdbcSkus
import com.microstock.catalogue.infrastructure.JdbcStorefront
import com.microstock.catalogue.infrastructure.LogoPalette
import com.microstock.catalogue.infrastructure.ObjectStorage
import com.microstock.catalogue.infrastructure.StorefrontRow
import com.microstock.catalogue.infrastructure.ThemeRow
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.BrandId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Body of `PUT /brands/{id}/storefront`. Colours are hex codes; the font comes from [ApprovedFont]. */
data class StorefrontInput(
    val slug: String?,
    val story: String?,
    val primaryColour: String,
    val accentColour: String?,
    val font: String,
    val deliveryFeePolicy: String,
    val absorbAbovePaise: Long?,
    val packingLabelNote: String?,
)

/**
 * The readability check returned with every save (CAT-07), for the brand portal's preview.
 *
 * @property readable every text/background pair reaches 4.5:1
 * @property adjusted a darker or lighter text tone was chosen automatically
 * @property fellBackToDefault the default theme is used because no readable combination existed
 * @property notes short notes to show next to the preview
 */
data class ContrastCheck(
    val readable: Boolean,
    val adjusted: Boolean,
    val fellBackToDefault: Boolean,
    val notes: List<String>,
)

/** A theme version as design tokens (CAT-06). */
data class ThemeView(
    val version: Int?,
    val primaryColour: String?,
    val accentColour: String?,
    val font: String,
    val tokens: Map<String, String>,
)

/** Storefront settings as the brand portal shows them. */
data class StorefrontSettingsView(
    val brandId: BrandId,
    val slug: String,
    val logoUrl: String?,
    val bannerUrl: String?,
    val story: String?,
    val deliveryFeePolicy: String,
    val absorbAbovePaise: Long?,
    val packingLabelNote: String?,
    val theme: ThemeView,
    val contrast: ContrastCheck?,
)

/** Result of a logo upload: the stored logo and colours suggested from it (CAT-06). */
data class LogoUploadView(
    val logoUrl: String,
    val suggestedColours: List<String>,
)

/** A product on the public brand page. */
data class StorefrontProduct(
    val id: com.microstock.shared.api.ids.SkuId,
    val name: String,
    val packSize: String,
    val mrpPaise: Long,
    val sellingPricePaise: Long,
    val imageUrls: List<String>,
    val description: String?,
)

/** `GET /storefront/{slug}`: one verified brand and only its products (CAT-02, CAT-03). */
data class StorefrontPage(
    val brandId: BrandId,
    val slug: String,
    val displayName: String,
    val logoUrl: String?,
    val bannerUrl: String?,
    val story: String?,
    val deliveryFeePolicy: String,
    val absorbAbovePaise: Long?,
    val theme: ThemeView,
    val products: List<StorefrontProduct>,
)

/** An image to stream back. */
class StoredImage(
    val bytes: ByteArray,
    val contentType: String,
)

/** Storefront use cases. */
@Service
class StorefrontService(
    private val brandService: BrandService,
    private val brands: JdbcBrands,
    private val skus: JdbcSkus,
    private val skuService: SkuService,
    private val storefront: JdbcStorefront,
    private val storage: ObjectStorage,
    private val logoPalette: LogoPalette,
) {
    private val themes = BrandThemeDeriver()

    /** The brand's Storefront settings (IDN-03: own brand or ops). */
    @Transactional(readOnly = true)
    fun settings(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): StorefrontSettingsView {
        val brand = brandService.accessible(caller, brandId)
        return view(brand, storefront.find(brandId) ?: defaults(brand), null)
    }

    /**
     * Saves the Storefront settings and theme, and returns the readability check.
     *
     * CAT-06: colours and font are turned into design tokens and saved as a new theme version when they
     * change. CAT-07: unreadable colours get an automatic text tone, or the default theme. Only colours,
     * logo, banner, story and font are brand-controlled; layout and checkout steps are fixed.
     * CAT-04: the delivery-fee policy is one of the three allowed policies.
     *
     * @throws ValidationException for bad colours, fonts, policies or a taken store address
     */
    @Transactional
    fun save(
        caller: AuthenticatedUser,
        brandId: BrandId,
        input: StorefrontInput,
    ): StorefrontSettingsView {
        val brand = brandService.accessible(caller, brandId)
        requireBrandTeam(caller)
        val policy = DeliveryFeePolicy.of(input.deliveryFeePolicy, input.absorbAbovePaise)
        val derived = themes.derive(input.primaryColour, input.accentColour, ApprovedFont.parse(input.font))
        updateSlug(brand, input.slug)
        val current = storefront.find(brandId) ?: defaults(brand)
        val themeVersion = saveThemeIfChanged(brand, current.themeVersion, input, derived)
        val saved =
            current.copy(
                story = input.story?.trim()?.ifBlank { null },
                deliveryFeePolicy = policy.code,
                absorbAbovePaise = (policy as? DeliveryFeePolicy.AbsorbAbove)?.threshold?.paise,
                packingLabelNote = input.packingLabelNote?.trim()?.ifBlank { null },
                themeVersion = themeVersion,
            )
        storefront.save(saved)
        val contrast = ContrastCheck(derived.readable, derived.adjusted, derived.fellBackToDefault, derived.notes)
        return view(requireNotNull(brands.find(brandId)), saved, contrast)
    }

    /** Stores a new logo and suggests brand colours from it (CAT-06). @throws ValidationException for non-images */
    @Transactional
    fun uploadLogo(
        caller: AuthenticatedUser,
        brandId: BrandId,
        contentType: String,
        bytes: ByteArray,
    ): LogoUploadView {
        val brand = brandService.accessible(caller, brandId)
        requireBrandTeam(caller)
        val key = storeImage(brand, "logos", contentType, bytes)
        storefront.save((storefront.find(brandId) ?: defaults(brand)).copy(logoKey = key))
        return LogoUploadView(SkuService.imageUrl(key), logoPalette.suggest(bytes))
    }

    /** Stores a new banner image. @throws ValidationException for non-images */
    @Transactional
    fun uploadBanner(
        caller: AuthenticatedUser,
        brandId: BrandId,
        contentType: String,
        bytes: ByteArray,
    ): StorefrontSettingsView {
        val brand = brandService.accessible(caller, brandId)
        requireBrandTeam(caller)
        val key = storeImage(brand, "banners", contentType, bytes)
        val saved = (storefront.find(brandId) ?: defaults(brand)).copy(bannerKey = key)
        storefront.save(saved)
        return view(brand, saved, null)
    }

    /**
     * The public brand page.
     *
     * CAT-02: only a verified brand has a page; anything else is "not found" (so an unverified brand's
     * page doesn't exist publicly). CAT-03: the page lists only this brand's active products, with no
     * other brands, search or recommendations.
     *
     * @throws NotFoundException for unknown or unverified brands
     */
    @Transactional(readOnly = true)
    fun publicPage(slug: String): StorefrontPage {
        val brand =
            brands.findBySlug(slug.lowercase())?.takeIf { it.status == BrandStatus.VERIFIED } ?: throw NotFoundException("Store", slug)
        val settings = storefront.find(brand.id) ?: defaults(brand)
        val active = skus.listForBrand(brand.id, SkuStatus.ACTIVE)
        val descriptions = skus.descriptions(active.map { it.id })
        val products =
            skuService.views(active).map {
                StorefrontProduct(it.id, it.name, it.packSize, it.mrpPaise, it.sellingPricePaise, it.imageUrls, descriptions[it.id])
            }
        return StorefrontPage(
            brand.id,
            brand.slug,
            brand.displayName,
            settings.logoKey?.let(SkuService::imageUrl),
            settings.bannerKey?.let(SkuService::imageUrl),
            settings.story,
            settings.deliveryFeePolicy,
            settings.absorbAbovePaise,
            theme(brand.id, settings.themeVersion),
            products,
        )
    }

    /** An image by key. @throws NotFoundException if there is none */
    fun image(key: String): StoredImage {
        val extension = key.substringAfterLast('.', "")
        val type =
            SkuService.IMAGE_TYPES.entries
                .firstOrNull { it.value == extension }
                ?.key ?: throw NotFoundException("Image", key)
        val bytes = runCatching { storage.get(key) }.getOrNull() ?: throw NotFoundException("Image", key)
        return StoredImage(bytes, type)
    }

    private fun saveThemeIfChanged(
        brand: BrandRow,
        currentVersion: Int?,
        input: StorefrontInput,
        derived: DerivedTheme,
    ): Int {
        val current = currentVersion?.let { storefront.theme(brand.id, it) }
        val primary = derived.primary.fill.hex
        val accent = input.accentColour?.takeIf { it.isNotBlank() }?.let { derived.accent.fill.hex }
        val unchanged = current?.let { it.primaryHex == primary && it.accentHex == accent && it.font == derived.font.name } == true
        if (unchanged) return requireNotNull(current).version
        return storefront.addTheme(
            brand.id,
            brand.cityId,
            ThemeRow(0, primary, accent, derived.font.name, derived.tokens, derived.fellBackToDefault, derived.notes),
        )
    }

    private fun updateSlug(
        brand: BrandRow,
        requested: String?,
    ) {
        if (requested.isNullOrBlank() || requested.trim().lowercase() == brand.slug) return
        val slug = BrandFormats.slug(requested)
        if (brands.slugTaken(slug)) {
            throw ValidationException(
                "The store address '$slug' is taken. Please choose another.",
                mapOf(
                    "field" to "slug",
                ),
            )
        }
        brands.updateSlug(brand.id, slug)
    }

    private fun storeImage(
        brand: BrandRow,
        folder: String,
        contentType: String,
        bytes: ByteArray,
    ): String {
        val extension = SkuService.IMAGE_TYPES[contentType] ?: throw ValidationException("Please upload a JPEG, PNG or WebP image.")
        if (bytes.isEmpty()) throw ValidationException("The image is empty.")
        return storage.put("$folder/${brand.id}", bytes, extension)
    }

    private fun theme(
        brandId: BrandId,
        version: Int?,
    ): ThemeView {
        val saved = version?.let { storefront.theme(brandId, it) }
        if (saved == null) {
            val default = themes.default(ApprovedFont.DEFAULT)
            return ThemeView(null, null, null, default.font.name, default.tokens)
        }
        return ThemeView(saved.version, saved.primaryHex, saved.accentHex, saved.font, saved.tokens)
    }

    private fun view(
        brand: BrandRow,
        row: StorefrontRow,
        contrast: ContrastCheck?,
    ) = StorefrontSettingsView(
        brand.id,
        brand.slug,
        row.logoKey?.let(SkuService::imageUrl),
        row.bannerKey?.let(SkuService::imageUrl),
        row.story,
        row.deliveryFeePolicy,
        row.absorbAbovePaise,
        row.packingLabelNote,
        theme(brand.id, row.themeVersion),
        contrast,
    )

    private fun defaults(brand: BrandRow) =
        StorefrontRow(brand.id, brand.cityId, null, null, null, DeliveryFeePolicy.PassToCustomer.code, null, null, null)

    private fun requireBrandTeam(caller: AuthenticatedUser) {
        if (Role.BRAND_USER !in caller.roles) throw DomainException(ErrorCode.FORBIDDEN, "Only the brand's team can change its Storefront.")
    }
}
