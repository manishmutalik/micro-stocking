// Storefront cart endpoints: create, read and edit a cart, and quote it. Signed-out (module 10).
// Module: orders (module 4). Rules: ORD-01, ORD-03, ORD-04, STF-02, STF-03.

package com.microstock.orders.web

import com.microstock.orders.application.CartLineInput
import com.microstock.orders.application.CartService
import com.microstock.orders.application.CartView
import com.microstock.orders.application.QuoteView
import com.microstock.orders.domain.DeliveryOption
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CartId
import com.microstock.shared.api.ids.SkuId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** One line in a cart request. A quantity of zero removes the SKU. */
data class CartLineBody(
    val skuId: UUID,
    val quantity: Int,
)

/** Body of `POST /storefront/{slug}/cart` and `PATCH /carts/{id}`: the cart's full list of lines. */
data class CartBody(
    val lines: List<CartLineBody> = emptyList(),
)

/**
 * Body of `POST /carts/{id}/quote`.
 *
 * @property deliveryOption `SAME_DAY` (default) or `EXPRESS`
 * @property latitude with [longitude]: the delivery location, to check serviceability (STF-02)
 */
data class QuoteBody(
    val deliveryOption: DeliveryOption = DeliveryOption.SAME_DAY,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** Cart endpoints for the Storefront. */
@RestController
@RequestMapping("/api/v1")
class CartController(
    private val carts: CartService,
) {
    /** Creates a cart for one brand's store (ORD-01). */
    @PostMapping("/storefront/{slug}/cart")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @PathVariable slug: String,
        @RequestBody body: CartBody,
    ): CartView = carts.create(slug, body.lines.map(::input))

    /** The cart, priced now. */
    @GetMapping("/carts/{id}")
    fun get(
        @PathVariable id: UUID,
    ): CartView = carts.get(CartId(id))

    /** Replaces the cart's lines. */
    @PatchMapping("/carts/{id}")
    fun update(
        @PathVariable id: UUID,
        @RequestBody body: CartBody,
    ): CartView = carts.update(CartId(id), body.lines.map(::input))

    /** Prices the cart: items, delivery fee, express option, total, and serviceability for a location. */
    @PostMapping("/carts/{id}/quote")
    fun quote(
        @PathVariable id: UUID,
        @RequestBody body: QuoteBody,
    ): QuoteView {
        val location =
            if (body.latitude != null && body.longitude != null) {
                runCatching {
                    GeoPoint(
                        body.latitude,
                        body.longitude,
                    )
                }.getOrElse { throw ValidationException("Please pick your location on the map.") }
            } else {
                null
            }
        return carts.quote(CartId(id), body.deliveryOption, location)
    }

    private fun input(line: CartLineBody) = CartLineInput(SkuId(line.skuId), line.quantity)
}
