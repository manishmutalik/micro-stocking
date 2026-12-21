// Turning a cart into an order: serviceability, stock hold, frozen prices, payment.
// Module: orders (module 4). Rules: ORD-01, ORD-02, ORD-03, ORD-04, ORD-05, ORD-06, INV-04, STF-02.

package com.microstock.orders.application

import com.microstock.catalogue.api.StorefrontSummary
import com.microstock.dispatch.api.DispatchApi
import com.microstock.dispatch.api.OrderPlanLine
import com.microstock.dispatch.api.OrderPlanRequest
import com.microstock.identity.api.IdentityApi
import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.ReservationLineRequest
import com.microstock.inventory.api.ReservationRequest
import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderPlaced
import com.microstock.orders.domain.DeliveryOption
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.domain.Price
import com.microstock.orders.infrastructure.AddressRow
import com.microstock.orders.infrastructure.CartRow
import com.microstock.orders.infrastructure.CustomerRow
import com.microstock.orders.infrastructure.JdbcCarts
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderLineRow
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.payments.api.PaymentSummary
import com.microstock.payments.api.PaymentsApi
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.CartId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

/** What the customer entered at checkout (design S4). */
data class CheckoutInput(
    val deliveryOption: DeliveryOption,
    val location: GeoPoint,
    val flat: String,
    val building: String,
    val landmark: String?,
    val instructions: String?,
)

/**
 * The placed order and the payment to complete (ORD-02: prepaid only).
 *
 * @property trackingToken the secret part of the tracking link `/t/{token}` (STF-05)
 * @property holdExpiresAt when the stock hold lapses if the payment isn't completed (INV-05)
 */
data class CheckoutView(
    val orderId: OrderId,
    val trackingToken: String,
    val totalPaise: Long,
    val payment: PaymentSummary,
    val holdExpiresAt: Instant,
)

/** The returning customer's saved details for one brand (design S3). */
data class SavedCustomerView(
    val phoneLast4: String,
    val address: SavedAddressView?,
)

/** A saved address. */
data class SavedAddressView(
    val flat: String,
    val building: String,
    val landmark: String?,
    val latitude: Double,
    val longitude: Double,
)

/** Checkout use cases. */
@Service
class CheckoutService(
    private val carts: JdbcCarts,
    private val cartService: CartService,
    private val orders: JdbcOrders,
    private val identity: IdentityApi,
    private val inventory: InventoryApi,
    private val payments: PaymentsApi,
    private val dispatch: DispatchApi,
    private val settings: SettingsService,
    private val areas: AreaLocator,
    private val cities: CityDirectory,
    private val outbox: EventOutbox,
    private val clock: Clock,
) {
    private val random = SecureRandom()

    /**
     * Places the order for cart [cartId] and starts its payment. Placing the same cart again returns
     * the same order, so a retried request never charges twice.
     *
     * @throws DomainException FORBIDDEN unless the caller signed in with a customer phone OTP
     * @throws ValidationException when the address is outside every open area (ORD-04) or the cart is empty
     * @throws DomainException INSUFFICIENT_STOCK when no stockist near the address has every item (INV-04)
     */
    @Transactional
    fun checkout(
        caller: AuthenticatedUser,
        cartId: CartId,
        input: CheckoutInput,
    ): CheckoutView {
        if (Role.CUSTOMER !in caller.roles) throw DomainException(ErrorCode.FORBIDDEN, VERIFY_PHONE)
        val cart = carts.find(cartId) ?: throw NotFoundException("Cart", cartId)
        orders.findByCart(cartId)?.let { return view(it) }
        if (cart.status != "OPEN") throw DomainException(ErrorCode.CONFLICT, "This cart was already used for an order.")
        val store = cartService.storeOf(cart)
        val priced = cartService.view(cart, store)
        val lines = orderableLines(priced)
        val area = openAreaAt(cart.cityId, input.location)
        val phone = identity.phoneOf(caller.userId) ?: throw DomainException(ErrorCode.FORBIDDEN, VERIFY_PHONE)
        val customer = orders.findOrCreateCustomer(store.brandId, cart.cityId, caller.userId, phone)
        val address = saveAddress(customer, input, area.id)

        // ORD-03 / ORD-05: priced by the same rules as the quote, and the settings used are stored.
        val price = cartService.price(cart.cityId, store, priced, input.deliveryOption)
        val order = newOrder(cart, store, customer, address, input, price)
        orders.insert(order, lines.map { OrderLineRow(it.skuId, it.name, it.packSize, Money(it.unitPricePaise), it.quantity) })

        // DSP-01 / DSP-02: dispatch chooses who packs the order (one stockist, or the fewest when split);
        // INV-04: the stock of each part is held at its stockist before payment.
        val plan = dispatch.planOrder(planRequest(order, store, address, area.name, lines))
        val holds =
            plan.parts.map { part ->
                inventory.reserve(
                    ReservationRequest(
                        order.id,
                        part.stockistId,
                        part.lines.map { (sku, qty) ->
                            ReservationLineRequest(sku, qty)
                        },
                    ),
                )
            }
        val reservation = holds.minBy { it.expiresAt }

        val payment = payments.start(order.id, store.brandId, cart.cityId, price.total)
        carts.markCheckedOut(cart.id)
        outbox.append(ORDERS_MODULE, OrderPlaced(order.id, store.brandId, price.total.paise, cart.cityId))
        return CheckoutView(order.id, order.trackingToken, price.total.paise, payment, reservation.expiresAt)
    }

    /** The signed-in customer's saved phone and latest address for the store [slug], if any. */
    @Transactional(readOnly = true)
    fun saved(
        caller: AuthenticatedUser,
        slug: String,
    ): SavedCustomerView {
        val store = cartService.storeBySlug(slug)
        val phone = identity.phoneOf(caller.userId) ?: throw DomainException(ErrorCode.FORBIDDEN, "Please verify your phone number first.")
        val address =
            orders.customer(store.brandId, caller.userId)?.let { orders.latestAddress(it) }?.let {
                SavedAddressView(it.flat, it.building, it.landmark, it.latitude, it.longitude)
            }
        return SavedCustomerView(phone.takeLast(PHONE_TAIL), address)
    }

    private fun view(order: OrderRow): CheckoutView {
        val payment = payments.forOrder(order.id) ?: error("Order ${order.id} has no payment")
        val expires = inventory.reservationsForOrder(order.id).minOfOrNull { it.expiresAt } ?: order.placedAt
        return CheckoutView(order.id, order.trackingToken, order.total.paise, payment, expires)
    }

    // What dispatch needs to place the order. The drop key identifies the address without showing it
    // (DSP-05: same address and slot, any brand, one drop); stockists never see customer details (ORD-06).
    private fun planRequest(
        order: OrderRow,
        store: StorefrontSummary,
        address: AddressRow,
        areaName: String,
        lines: List<CartLineView>,
    ) = OrderPlanRequest(
        orderId = order.id,
        cityId = order.cityId,
        brandId = store.brandId,
        brandName = store.displayName,
        channel = "STOREFRONT",
        orderCode = orderCode(order.id),
        orderValuePaise = order.total.paise,
        areaId = order.areaId,
        location = GeoPoint(address.latitude, address.longitude),
        dropKey = dropKey(address),
        dropLabel = "${address.building} · $areaName",
        expressDelivery = order.deliveryOption == DeliveryOption.EXPRESS,
        slotDate = order.slotDate,
        windowStart = order.windowStart,
        windowEnd = order.windowEnd,
        instructions = null,
        lines = lines.map { OrderPlanLine(it.skuId, it.name, it.packSize, it.quantity) },
    )

    // ORD-04: same-day orders get the window; express gets the next two hours.
    private fun slot(
        cityId: CityId,
        option: DeliveryOption,
    ): Pair<ZonedDateTime, ZonedDateTime> {
        val zone = cities.city(cityId)?.timezone ?: error("Unknown city $cityId")
        return when (option) {
            DeliveryOption.SAME_DAY -> {
                val slot = cartService.sameDaySlot(cityId)
                slot.date.atTime(slot.window.start).atZone(zone) to slot.date.atTime(slot.window.end).atZone(zone)
            }
            DeliveryOption.EXPRESS -> {
                val start = ZonedDateTime.now(clock.withZone(zone)).truncatedTo(ChronoUnit.MINUTES)
                start to start.plus(EXPRESS_WITHIN)
            }
        }
    }

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun orderableLines(priced: CartView): List<CartLineView> {
        val lines = priced.lines.filter { it.available }
        if (lines.isEmpty()) throw ValidationException("Your cart is empty.")
        if (lines.size != priced.lines.size) throw ValidationException("Please remove the items that are no longer sold.")
        return lines
    }

    // ORD-04 / STF-02: refuse an address outside every open area before any payment.
    private fun openAreaAt(
        cityId: CityId,
        location: GeoPoint,
    ) = areas.areaContaining(cityId, location)?.takeIf { it.status == "OPEN" }
        ?: throw ValidationException(
            "We don't deliver to this address yet. Please try another address in Pune.",
            mapOf("field" to "location"),
        )

    private fun saveAddress(
        customer: CustomerRow,
        input: CheckoutInput,
        areaId: AreaId,
    ): AddressRow {
        val address =
            AddressRow(
                UUID.randomUUID(),
                input.flat.trim(),
                input.building.trim(),
                input.landmark?.trim()?.ifBlank { null },
                input.location.latitude,
                input.location.longitude,
                areaId,
            )
        orders.insertAddress(customer, address)
        return address
    }

    @Suppress("LongParameterList")
    private fun newOrder(
        cart: CartRow,
        store: StorefrontSummary,
        customer: CustomerRow,
        address: AddressRow,
        input: CheckoutInput,
        price: Price,
    ): OrderRow {
        val slot = slot(cart.cityId, input.deliveryOption)
        return OrderRow(
            id = OrderId.new(),
            cityId = cart.cityId,
            brandId = store.brandId,
            cartId = cart.id,
            customerId = customer.id,
            addressId = address.id,
            areaId = address.areaId,
            deliveryOption = input.deliveryOption,
            slotDate = slot.first.toLocalDate(),
            windowStart = slot.first.toLocalTime(),
            windowEnd = slot.second.toLocalTime(),
            status = OrderStatus.PLACED,
            items = price.items,
            customerDeliveryFee = price.customerDeliveryFee,
            brandDeliveryFee = price.brandDeliveryFee,
            expressFee = price.expressFee,
            total = price.total,
            appliedSettings = settings.snapshot(APPLIED_SETTINGS, cart.cityId),
            deliveryFeePolicy = store.deliveryFeePolicy + (store.absorbAbove?.let { ":${it.paise}" } ?: ""),
            trackingToken = newToken(),
            instructions = input.instructions?.trim()?.ifBlank { null },
            placedAt = Instant.now(clock),
        )
    }

    private companion object {
        const val DROP_KEY_LENGTH = 24
        const val ORDER_CODE_LENGTH = 6

        /** Short code printed on the pack and read out to riders, e.g. `#4F2A9C`. */
        fun orderCode(id: OrderId) =
            "#" +
                id.value
                    .toString()
                    .replace("-", "")
                    .takeLast(ORDER_CODE_LENGTH)
                    .uppercase()

        /** DSP-05: a hash of the normalised address and its map point (about 11 m), so equal addresses match. */
        fun dropKey(address: AddressRow): String {
            val text =
                listOf(address.flat, address.building)
                    .joinToString("|") { it.lowercase().replace(Regex("[^a-z0-9]"), "") } +
                    "|%.4f|%.4f".format(java.util.Locale.ROOT, address.latitude, address.longitude)
            val digest =
                java.security.MessageDigest
                    .getInstance("SHA-256")
                    .digest(text.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(DROP_KEY_LENGTH)
        }

        const val VERIFY_PHONE = "Please verify your phone number first."
        const val TOKEN_BYTES = 18
        const val PHONE_TAIL = 4
        val EXPRESS_WITHIN: Duration = Duration.ofHours(2)

        // ORD-05: the settings that priced the order, stored on it.
        val APPLIED_SETTINGS =
            listOf(
                SettingKey.FEES_DELIVERY_PER_ORDER,
                SettingKey.DELIVERY_EXPRESS_FEE,
                SettingKey.DELIVERY_SAME_DAY_WINDOW,
                SettingKey.DELIVERY_SMALL_ORDER_THRESHOLD,
                SettingKey.PLAN_STOREFRONT_COMMISSION_PCT,
                SettingKey.PLAN_STOREFRONT_PICK_FEE,
                SettingKey.RESERVATION_HOLD_MINUTES,
                SettingKey.DISPATCH_PLAN_LEAD_MINUTES,
            )
    }
}
