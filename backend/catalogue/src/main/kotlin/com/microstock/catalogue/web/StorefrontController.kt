// Storefront settings (brand users) and the public brand page, images and plan prices.
// Module: catalogue (module 2). Rules: CAT-02, CAT-03, CAT-04, CAT-06, CAT-07.

package com.microstock.catalogue.web

import com.microstock.catalogue.application.LogoUploadView
import com.microstock.catalogue.application.PlanCatalogue
import com.microstock.catalogue.application.PlanView
import com.microstock.catalogue.application.StorefrontInput
import com.microstock.catalogue.application.StorefrontPage
import com.microstock.catalogue.application.StorefrontService
import com.microstock.catalogue.application.StorefrontSettingsView
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.Duration
import java.util.UUID

/**
 * Body of `PUT /brands/{id}/storefront`.
 *
 * @property deliveryFeePolicy CAT-04: `PASS_TO_CUSTOMER`, `ABSORB` or `ABSORB_ABOVE` (then set [absorbAbovePaise])
 * @property font one of the approved fonts (CAT-06), e.g. `FRAUNCES`
 */
data class StorefrontBody(
    val slug: String? = null,
    val story: String? = null,
    @field:NotBlank(message = "Please choose a primary colour.") val primaryColour: String,
    val accentColour: String? = null,
    val font: String = "PLUS_JAKARTA_SANS",
    val deliveryFeePolicy: String = "PASS_TO_CUSTOMER",
    val absorbAbovePaise: Long? = null,
    val packingLabelNote: String? = null,
)

/** Storefront endpoints. */
@RestController
@RequestMapping("/api/v1")
class StorefrontController(
    private val storefront: StorefrontService,
    private val plans: PlanCatalogue,
) {
    /** The brand's Storefront settings and theme. */
    @GetMapping("/brands/{brandId}/storefront")
    fun settings(
        @PathVariable brandId: UUID,
    ): StorefrontSettingsView = storefront.settings(CurrentUser.require(), BrandId(brandId))

    /** Saves Storefront settings, theme and delivery-fee policy; returns a contrast check (CAT-07). */
    @PutMapping("/brands/{brandId}/storefront")
    fun save(
        @PathVariable brandId: UUID,
        @Valid @RequestBody body: StorefrontBody,
    ): StorefrontSettingsView =
        storefront.save(
            CurrentUser.require(),
            BrandId(brandId),
            StorefrontInput(
                body.slug,
                body.story,
                body.primaryColour,
                body.accentColour,
                body.font,
                body.deliveryFeePolicy,
                body.absorbAbovePaise,
                body.packingLabelNote,
            ),
        )

    /** Uploads the logo and returns colours suggested from it (CAT-06). */
    @PostMapping("/brands/{brandId}/storefront/logo", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun logo(
        @PathVariable brandId: UUID,
        @RequestPart("file") file: MultipartFile,
    ): LogoUploadView = storefront.uploadLogo(CurrentUser.require(), BrandId(brandId), file.contentType ?: "", file.bytes)

    /** Uploads the banner image. */
    @PostMapping("/brands/{brandId}/storefront/banner", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun banner(
        @PathVariable brandId: UUID,
        @RequestPart("file") file: MultipartFile,
    ): StorefrontSettingsView = storefront.uploadBanner(CurrentUser.require(), BrandId(brandId), file.contentType ?: "", file.bytes)

    /** Public brand page: verified brands only, only their products (CAT-02, CAT-03). 404 otherwise. */
    @GetMapping("/storefront/{slug}")
    fun page(
        @PathVariable slug: String,
    ): StorefrontPage = storefront.publicPage(slug)

    /** Public plan prices for sign-up (from Business settings). */
    @GetMapping("/plans")
    fun plans(
        @RequestParam(required = false) cityId: UUID?,
    ): List<PlanView> = plans.plans(cityId?.let(::CityId))

    /** Serves a stored image (product photos, logos, banners) by its key. */
    @GetMapping("/catalogue/images/**")
    fun image(request: HttpServletRequest): ResponseEntity<ByteArray> {
        val image = storefront.image(request.requestURI.substringAfter("/api/v1/catalogue/images/"))
        return ResponseEntity
            .ok()
            .contentType(MediaType.parseMediaType(image.contentType))
            .cacheControl(CacheControl.maxAge(Duration.ofDays(IMAGE_CACHE_DAYS)).cachePublic())
            .body(image.bytes)
    }

    private companion object {
        // Image keys are unique per upload, so a stored image never changes and can be cached long.
        const val IMAGE_CACHE_DAYS = 30L
    }
}
