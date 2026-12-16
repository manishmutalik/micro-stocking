// SKU endpoints for brand users. Module: catalogue (module 2). Rules: CAT-01, BRP-04, IDN-03.

package com.microstock.catalogue.web

import com.microstock.catalogue.application.SkuInput
import com.microstock.catalogue.application.SkuPatch
import com.microstock.catalogue.application.SkuService
import com.microstock.catalogue.application.SkuView
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

/** Body of `POST /brands/{id}/skus`. Money in paise (PAY-01). */
data class SkuBody(
    @field:NotBlank(message = "Please enter the product name.") val name: String,
    @field:NotBlank(message = "Please enter the pack size, e.g. 500 g.") val packSize: String,
    val mrpPaise: Long,
    val sellingPricePaise: Long,
    val weightGrams: Int,
    val shelfLifeMonths: Int,
    @field:NotBlank(message = "Please enter the barcode.") val barcode: String,
    val coldChain: Boolean = false,
)

/** SKU endpoints. */
@RestController
@RequestMapping("/api/v1")
class SkuController(
    private val skus: SkuService,
) {
    /** A brand's SKUs (own brand, or ops). */
    @GetMapping("/brands/{brandId}/skus")
    fun list(
        @PathVariable brandId: UUID,
    ): List<SkuView> = skus.list(CurrentUser.require(), BrandId(brandId))

    /**
     * Adds a SKU (CAT-01: refused if it needs a cold chain or has under `shelfLife.minMonthsAtInbound`).
     *
     * @throws com.microstock.shared.api.errors.DomainException SKU_REJECTED (422) with each reason in plain words
     */
    @PostMapping("/brands/{brandId}/skus")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @PathVariable brandId: UUID,
        @Valid @RequestBody body: SkuBody,
    ): SkuView =
        skus.create(
            CurrentUser.require(),
            BrandId(brandId),
            SkuInput(
                body.name,
                body.packSize,
                body.mrpPaise,
                body.sellingPricePaise,
                body.weightGrams,
                body.shelfLifeMonths,
                body.barcode,
                body.coldChain,
            ),
        )

    /** Edits a SKU or takes it off sale (`status: INACTIVE`). */
    @PatchMapping("/skus/{id}")
    fun update(
        @PathVariable id: UUID,
        @RequestBody patch: SkuPatch,
    ): SkuView = skus.update(CurrentUser.require(), SkuId(id), patch)

    /** Adds a product photo. */
    @PostMapping("/skus/{id}/images", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun addImage(
        @PathVariable id: UUID,
        @RequestPart("file") file: MultipartFile,
    ): SkuView = skus.addImage(CurrentUser.require(), SkuId(id), file.contentType ?: "", file.bytes)
}
