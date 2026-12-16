// Brand SKUs: add, edit, deactivate, add images. Module: catalogue (module 2).
// Rules: CAT-01 (shelf life and cold chain), BRP-04 (plain-language rejections), IDN-03.

package com.microstock.catalogue.application

import com.microstock.catalogue.api.CATALOGUE_MODULE
import com.microstock.catalogue.api.SkuCreated
import com.microstock.catalogue.api.SkuDeactivated
import com.microstock.catalogue.api.SkuStatus
import com.microstock.catalogue.api.SkuUpdated
import com.microstock.catalogue.domain.SkuCandidate
import com.microstock.catalogue.domain.SkuRules
import com.microstock.catalogue.infrastructure.JdbcSkus
import com.microstock.catalogue.infrastructure.ObjectStorage
import com.microstock.catalogue.infrastructure.SkuRow
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/** The fields of a SKU a brand enters. Money is integer paise (PAY-01). */
data class SkuInput(
    val name: String,
    val packSize: String,
    val mrpPaise: Long,
    val sellingPricePaise: Long,
    val weightGrams: Int,
    val shelfLifeMonths: Int,
    val barcode: String,
    val coldChain: Boolean,
)

/** A partial edit: only the fields given change. `status` may be `ACTIVE` or `INACTIVE`. */
data class SkuPatch(
    val name: String? = null,
    val packSize: String? = null,
    val mrpPaise: Long? = null,
    val sellingPricePaise: Long? = null,
    val weightGrams: Int? = null,
    val shelfLifeMonths: Int? = null,
    val barcode: String? = null,
    val coldChain: Boolean? = null,
    val status: SkuStatus? = null,
)

/** A SKU with its image URLs. */
data class SkuView(
    val id: SkuId,
    val brandId: BrandId,
    val name: String,
    val packSize: String,
    val mrpPaise: Long,
    val sellingPricePaise: Long,
    val weightGrams: Int,
    val shelfLifeMonths: Int,
    val barcode: String,
    val coldChain: Boolean,
    val status: SkuStatus,
    val imageUrls: List<String>,
    val updatedAt: Instant,
)

/** SKU use cases. */
@Service
class SkuService(
    private val skus: JdbcSkus,
    private val brands: BrandService,
    private val storage: ObjectStorage,
    private val settings: SettingsService,
    private val outbox: EventOutbox,
) {
    /** The SKUs of one brand (IDN-03: own brand, or ops). */
    @Transactional(readOnly = true)
    fun list(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): List<SkuView> {
        brands.accessible(caller, brandId)
        return views(skus.listForBrand(brandId))
    }

    /**
     * Adds a SKU to the caller's brand and publishes `SkuCreated`.
     *
     * @throws DomainException with SKU_REJECTED (CAT-01) listing every reason in plain words
     */
    @Transactional
    fun create(
        caller: AuthenticatedUser,
        brandId: BrandId,
        input: SkuInput,
    ): SkuView {
        val brand = brands.accessible(caller, brandId)
        requireBrandTeam(caller)
        val row =
            SkuRow(
                SkuId.new(),
                brand.cityId,
                brandId,
                input.name.trim(),
                input.packSize.trim(),
                Money(input.mrpPaise),
                Money(input.sellingPricePaise),
                input.weightGrams,
                input.shelfLifeMonths,
                input.barcode.trim(),
                input.coldChain,
                SkuStatus.ACTIVE,
                Instant.now(),
            )
        validate(row)
        skus.insert(row)
        outbox.append(CATALOGUE_MODULE, SkuCreated(row.id, brandId, row.name, row.sellingPrice.paise, row.cityId))
        return views(listOf(row)).single()
    }

    /**
     * Edits a SKU. Publishes `SkuDeactivated` when it is taken off sale, otherwise `SkuUpdated`.
     *
     * @throws NotFoundException if the SKU isn't the caller's brand's (IDN-03)
     * @throws DomainException with SKU_REJECTED if the edit breaks CAT-01
     */
    @Transactional
    fun update(
        caller: AuthenticatedUser,
        id: SkuId,
        patch: SkuPatch,
    ): SkuView {
        val current = owned(caller, id)
        requireBrandTeam(caller)
        if (patch.status == SkuStatus.REJECTED) throw ValidationException("A SKU can be made active or inactive.")
        val updated =
            current.copy(
                name = patch.name?.trim() ?: current.name,
                packSize = patch.packSize?.trim() ?: current.packSize,
                mrp = patch.mrpPaise?.let(::Money) ?: current.mrp,
                sellingPrice = patch.sellingPricePaise?.let(::Money) ?: current.sellingPrice,
                weightGrams = patch.weightGrams ?: current.weightGrams,
                shelfLifeMonths = patch.shelfLifeMonths ?: current.shelfLifeMonths,
                barcode = patch.barcode?.trim() ?: current.barcode,
                coldChain = patch.coldChain ?: current.coldChain,
                status = patch.status ?: current.status,
            )
        if (updated.status == SkuStatus.ACTIVE) validate(updated)
        skus.update(updated)
        val event =
            if (current.status != SkuStatus.INACTIVE && updated.status == SkuStatus.INACTIVE) {
                SkuDeactivated(id, current.brandId, current.cityId)
            } else {
                SkuUpdated(id, current.brandId, changedFields(current, updated), current.cityId)
            }
        outbox.append(CATALOGUE_MODULE, event)
        return views(listOf(updated)).single()
    }

    /** Adds a product photo (JPEG, PNG or WebP). @throws ValidationException for other files */
    @Transactional
    fun addImage(
        caller: AuthenticatedUser,
        id: SkuId,
        contentType: String,
        bytes: ByteArray,
    ): SkuView {
        val sku = owned(caller, id)
        requireBrandTeam(caller)
        val extension = IMAGE_TYPES[contentType] ?: throw ValidationException("Please upload a JPEG, PNG or WebP image.")
        if (bytes.isEmpty()) throw ValidationException("The image is empty.")
        skus.addImage(sku, storage.put("sku-images/${sku.brandId}", bytes, extension), contentType)
        return views(listOf(sku)).single()
    }

    /** Views of [rows] with their image URLs. */
    internal fun views(rows: List<SkuRow>): List<SkuView> {
        val images = skus.images(rows.map { it.id }).groupBy { it.skuId }
        return rows.map { r ->
            SkuView(
                r.id,
                r.brandId,
                r.name,
                r.packSize,
                r.mrp.paise,
                r.sellingPrice.paise,
                r.weightGrams,
                r.shelfLifeMonths,
                r.barcode,
                r.coldChain,
                r.status,
                images[r.id].orEmpty().map { imageUrl(it.storageKey) },
                r.updatedAt,
            )
        }
    }

    // CAT-01 (and basic price sanity) with the minimum from `shelfLife.minMonthsAtInbound` (Business settings).
    private fun validate(row: SkuRow) {
        val minShelfLife = settings.number(SettingKey.SHELF_LIFE_MIN_MONTHS_AT_INBOUND, row.cityId)
        val rejections =
            SkuRules.rejections(SkuCandidate(row.shelfLifeMonths, row.coldChain, row.mrp, row.sellingPrice, row.weightGrams), minShelfLife)
        if (row.name.isBlank()) throw ValidationException("Please enter the product name.", mapOf("field" to "name"))
        if (rejections.isNotEmpty()) {
            throw DomainException(
                CatalogueErrors.SKU_REJECTED,
                rejections.joinToString(" ") { it.message },
                mapOf("rejections" to rejections.map { mapOf("field" to it.field, "message" to it.message) }),
            )
        }
        if (skus.barcodeTaken(row.barcode, except = row.id)) {
            throw ValidationException("Another product already uses barcode ${row.barcode}.", mapOf("field" to "barcode"))
        }
    }

    // IDN-03: a SKU is reachable only through its own brand.
    private fun owned(
        caller: AuthenticatedUser,
        id: SkuId,
    ): SkuRow {
        val sku = skus.find(id)
        if (sku == null || !caller.canAccessBrand(sku.brandId)) throw NotFoundException("SKU", id)
        return sku
    }

    private fun requireBrandTeam(caller: AuthenticatedUser) {
        if (Role.BRAND_USER !in caller.roles) throw DomainException(ErrorCode.FORBIDDEN, "Only the brand's team can change its products.")
    }

    private fun changedFields(
        before: SkuRow,
        after: SkuRow,
    ): List<String> =
        buildList {
            if (before.name != after.name) add("name")
            if (before.packSize != after.packSize) add("packSize")
            if (before.mrp != after.mrp) add("mrp")
            if (before.sellingPrice != after.sellingPrice) add("sellingPrice")
            if (before.weightGrams != after.weightGrams) add("weightGrams")
            if (before.shelfLifeMonths != after.shelfLifeMonths) add("shelfLifeMonths")
            if (before.barcode != after.barcode) add("barcode")
            if (before.coldChain != after.coldChain) add("coldChain")
            if (before.status != after.status) add("status")
        }

    internal companion object {
        val IMAGE_TYPES = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp")

        /** Public URL path of a stored image. */
        fun imageUrl(key: String) = "/api/v1/catalogue/images/$key"
    }
}
