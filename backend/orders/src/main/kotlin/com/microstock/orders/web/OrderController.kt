// Checkout, the tracking page and the brand's order list. Module: orders (module 4).
// Rules: ORD-02, ORD-04, ORD-07, STF-02, STF-05, IDN-03.

package com.microstock.orders.web

import com.microstock.orders.application.BrandOrderView
import com.microstock.orders.application.BrandOrdersService
import com.microstock.orders.application.CheckoutInput
import com.microstock.orders.application.CheckoutService
import com.microstock.orders.application.CheckoutView
import com.microstock.orders.application.IssueKind
import com.microstock.orders.application.SavedCustomerView
import com.microstock.orders.application.TrackingService
import com.microstock.orders.application.TrackingView
import com.microstock.orders.domain.DeliveryOption
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CartId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDate
import java.util.UUID

/** Body of `POST /carts/{id}/checkout` (design S4). */
data class CheckoutBody(
    val deliveryOption: DeliveryOption = DeliveryOption.SAME_DAY,
    val latitude: Double,
    val longitude: Double,
    @field:NotBlank(message = "Please enter your flat or house number.") val flat: String,
    @field:NotBlank(message = "Please enter your building or street.") val building: String,
    val landmark: String? = null,
    val instructions: String? = null,
)

/** Body of `POST /tracking/{token}/reschedule`. */
data class RescheduleBody(
    val date: LocalDate,
)

/** Body of `POST /tracking/{token}/instructions`. */
data class InstructionsBody(
    val instructions: String = "",
)

/** Order endpoints. */
@RestController
@RequestMapping("/api/v1")
class OrderController(
    private val checkout: CheckoutService,
    private val tracking: TrackingService,
    private val brandOrders: BrandOrdersService,
) {
    /**
     * Places the order for a cart and starts its payment (customer phone OTP token). Repeating the
     * call for the same cart returns the same order.
     */
    @PostMapping("/carts/{id}/checkout")
    @ResponseStatus(HttpStatus.CREATED)
    fun checkout(
        @PathVariable id: UUID,
        @Valid @RequestBody body: CheckoutBody,
    ): CheckoutView =
        checkout.checkout(
            CurrentUser.require(),
            CartId(id),
            CheckoutInput(
                body.deliveryOption,
                point(body.latitude, body.longitude),
                body.flat,
                body.building,
                body.landmark,
                body.instructions,
            ),
        )

    /** The signed-in customer's saved details for one store (returning customer, design S3). */
    @GetMapping("/storefront/{slug}/me")
    fun saved(
        @PathVariable slug: String,
    ): SavedCustomerView = checkout.saved(CurrentUser.require(), slug)

    /** The tracking page, from its signed link (STF-05: no sign-in). */
    @GetMapping("/tracking/{token}")
    fun track(
        @PathVariable token: String,
    ): TrackingView = tracking.view(token)

    /** Moves the delivery to another day. */
    @PostMapping("/tracking/{token}/reschedule")
    fun reschedule(
        @PathVariable token: String,
        @RequestBody body: RescheduleBody,
    ): TrackingView = tracking.reschedule(token, body.date)

    /** Saves instructions for the rider. */
    @PostMapping("/tracking/{token}/instructions")
    fun instructions(
        @PathVariable token: String,
        @RequestBody body: InstructionsBody,
    ): TrackingView = tracking.instructions(token, body.instructions)

    /** Reports an issue, with an optional photo (ORD-07, design S6). */
    @PostMapping("/tracking/{token}/issues", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun issue(
        @PathVariable token: String,
        @RequestParam kind: IssueKind,
        @RequestParam(required = false) note: String?,
        @RequestPart(name = "photo", required = false) photo: MultipartFile?,
    ): TrackingView = tracking.reportIssue(token, kind, note, photo?.takeIf { !it.isEmpty }?.bytes, photo?.contentType)

    /** The brand's orders, newest first (brand portal). */
    @GetMapping("/brands/{brandId}/orders")
    fun brandOrders(
        @PathVariable brandId: UUID,
    ): List<BrandOrderView> = brandOrders.list(CurrentUser.require(), BrandId(brandId))

    private fun point(
        latitude: Double,
        longitude: Double,
    ): GeoPoint =
        runCatching { GeoPoint(latitude, longitude) }.getOrElse {
            throw ValidationException(
                "Please pick your location on the map.",
                mapOf(
                    "field" to "location",
                ),
            )
        }
}
