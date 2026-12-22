// The tracking page behind the signed link, and customer self-service on it.
// Module: orders (module 4). Rules: ORD-07, STF-05.

package com.microstock.orders.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.dispatch.api.DispatchApi
import com.microstock.orders.api.ORDERS_MODULE
import com.microstock.orders.api.OrderIssueReported
import com.microstock.orders.domain.DeliveryOption
import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.domain.TimeLabels
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.orders.infrastructure.OrderRow
import com.microstock.payments.api.PaymentStatus
import com.microstock.payments.api.PaymentsApi
import com.microstock.payments.api.RefundChargedTo
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.PaymentId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * One step of the tracking timeline (design S5).
 *
 * @property state `DONE`, `CURRENT` or `UPCOMING`
 */
data class TimelineStep(
    val key: String,
    val label: String,
    val state: String,
    val at: Instant?,
)

/** A line on the tracking page. */
data class TrackingLine(
    val name: String,
    val packSize: String,
    val quantity: Int,
    val lineTotalPaise: Long,
)

/** An issue the customer reported, with what happens next in one line. */
data class TrackingIssue(
    val kind: String,
    val resolution: String,
    val message: String,
    val at: Instant,
)

/**
 * The tracking page (STF-05): the brand's name and logo, never the network's.
 *
 * @property headline e.g. "Order confirmed"
 * @property arrival e.g. "Arriving today, 6–9 pm"
 * @property paymentId set while the payment is still to be completed, so the page can resume it
 * @property canChange the customer may still reschedule or add instructions (before pickup)
 * @property canReport the customer may report an issue (paid orders)
 */
data class TrackingView(
    val orderId: OrderId,
    val orderNumber: String,
    val brandName: String,
    val brandSlug: String,
    val logoUrl: String?,
    val status: OrderStatus,
    val headline: String,
    val arrival: String,
    val timeline: List<TimelineStep>,
    val lines: List<TrackingLine>,
    val itemsPaise: Long,
    val deliveryFeePaise: Long,
    val expressFeePaise: Long,
    val totalPaise: Long,
    val refundedPaise: Long,
    val paymentMethod: String?,
    val paymentId: PaymentId?,
    val address: String,
    val instructions: String?,
    val issues: List<TrackingIssue>,
    val canChange: Boolean,
    val canReport: Boolean,
    val rescheduleDates: List<LocalDate>,
)

/** Issue kinds on the "What went wrong?" sheet (design S6). */
enum class IssueKind { DAMAGED, MISSING, WRONG_ITEM, LATE }

/** Tracking page use cases. Every call is addressed by the order's secret tracking token. */
@Service
class TrackingService(
    private val orders: JdbcOrders,
    private val catalogue: CatalogueApi,
    private val payments: PaymentsApi,
    private val settings: SettingsService,
    private val cities: CityDirectory,
    private val outbox: EventOutbox,
    private val dispatch: DispatchApi,
    private val inbox: ExceptionsInbox,
    private val clock: Clock,
) {
    /** The tracking page. @throws NotFoundException for an unknown token */
    @Transactional(readOnly = true)
    fun view(token: String): TrackingView = view(find(token))

    /**
     * Moves the delivery to the same window on another of the next few days.
     *
     * @throws ValidationException if the order is already with a rider or the date isn't offered
     */
    @Transactional
    fun reschedule(
        token: String,
        date: LocalDate,
    ): TrackingView {
        val order = find(token)
        if (!order.status.changeable ||
            order.status == OrderStatus.PLACED
        ) {
            throw ValidationException("This order can't be rescheduled any more.")
        }
        if (date !in rescheduleDates(order)) throw ValidationException("Please choose one of the dates shown.")
        orders.reschedule(order, date)
        orders.addHistory(order.id, order.cityId, order.status, "Rescheduled to $date")
        // Dispatch moves the packing to the new day, with another stockist if needed (DSP-03).
        dispatch.orderRescheduled(order.id, date, order.windowStart, order.windowEnd)
        return view(find(token))
    }

    /** Saves delivery instructions for the rider (before pickup). */
    @Transactional
    fun instructions(
        token: String,
        text: String,
    ): TrackingView {
        val order = find(token)
        if (!order.status.changeable) throw ValidationException("The rider already has this order.")
        if (text.length > MAX_INSTRUCTIONS) throw ValidationException("Please keep instructions under $MAX_INSTRUCTIONS characters.")
        orders.setInstructions(order.id, text.trim().ifBlank { null })
        return view(find(token))
    }

    /**
     * Records an issue and applies ORD-07's automatic fixes: a late delivery refunds the delivery fee;
     * a damaged item with a photo is reshipped when its value is under `support.autoReshipLimit`
     * (off while that setting has no value); everything else goes to the ops exceptions inbox.
     */
    @Transactional
    fun reportIssue(
        token: String,
        kind: IssueKind,
        note: String?,
        photo: ByteArray?,
        photoType: String?,
    ): TrackingView {
        val order = find(token)
        if (order.status in
            setOf(OrderStatus.PLACED, OrderStatus.CANCELLED)
        ) {
            throw ValidationException("This order wasn't paid, so there's nothing to report.")
        }
        if (photo != null && photoType !in PHOTO_TYPES) throw ValidationException("Please add a JPEG, PNG or WebP photo.")
        val resolution =
            when (kind) {
                IssueKind.LATE -> if (lateAndRefundable(order)) refundDeliveryFee(order) else OPS_REVIEW
                IssueKind.DAMAGED -> if (photo != null && underReshipLimit(order)) RESHIP else OPS_REVIEW
                IssueKind.MISSING, IssueKind.WRONG_ITEM -> OPS_REVIEW
            }
        val issue = orders.insertIssue(order, kind.name, note?.trim()?.ifBlank { null }, photo, photoType, resolution)
        if (resolution == OPS_REVIEW) raiseForOps(order, kind, issue.id, note)
        outbox.append(ORDERS_MODULE, OrderIssueReported(order.id, order.brandId, kind.name, resolution, order.cityId))
        return view(find(token))
    }

    // ORD-07: everything not fixed automatically goes to the ops exceptions inbox.
    private fun raiseForOps(
        order: OrderRow,
        kind: IssueKind,
        issueId: java.util.UUID,
        note: String?,
    ) {
        val brand = catalogue.brand(order.brandId)?.displayName ?: ""
        val canRefundFee = order.customerDeliveryFee.paise > 0 && orders.issues(order.id).none { it.resolution == DELIVERY_FEE_REFUNDED }
        inbox.raise(
            NewException(
                cityId = order.cityId,
                kind = ExceptionKind.CUSTOMER_ISSUE,
                module = ORDERS_MODULE,
                referenceType = "OrderIssue",
                referenceId = issueId.toString(),
                orderId = order.id,
                title = "${kind.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }} · $brand",
                detail = note?.trim()?.ifBlank { null } ?: "Reported from the tracking page",
                dueAt = null,
                suggestedAction = if (canRefundFee) "REFUND_DELIVERY_FEE" else "REFUND_ORDER",
                suggestedLabel = if (canRefundFee) "Refund delivery fee" else "Refund the order",
                data =
                    mapOf(
                        "issueId" to issueId.toString(),
                        "deliveryFeePaise" to order.customerDeliveryFee.paise,
                        "totalPaise" to order.total.paise,
                    ),
            ),
        )
    }

    private fun lateAndRefundable(order: OrderRow): Boolean {
        val zone = cities.city(order.cityId)?.timezone ?: return false
        val due = order.slotDate.atTime(order.windowEnd).atZone(zone)
        val refunded = orders.issues(order.id).any { it.resolution == DELIVERY_FEE_REFUNDED }
        return ZonedDateTime.now(clock).isAfter(due) && order.customerDeliveryFee.paise > 0 && !refunded
    }

    private fun refundDeliveryFee(order: OrderRow): String {
        payments.refund(order.id, order.customerDeliveryFee, "ORD-07 late delivery: delivery fee refunded", RefundChargedTo.NETWORK)
        return DELIVERY_FEE_REFUNDED
    }

    // TODO(decision: support.autoReshipLimit): no value yet, so auto-reship stays off (handover).
    // TODO(step 5): a reship creates a new delivery through dispatch.
    private fun underReshipLimit(order: OrderRow): Boolean {
        val limit = settings.moneyOrNull(SettingKey.SUPPORT_AUTO_RESHIP_LIMIT, order.cityId) ?: return false
        return order.items <= limit
    }

    private fun find(token: String): OrderRow = orders.findByToken(token) ?: throw NotFoundException("Order", "tracking link")

    private fun view(order: OrderRow): TrackingView {
        val store = catalogue.storefront(order.brandId) ?: throw DomainException(ErrorCode.NOT_FOUND, "Store not found")
        val payment = payments.forOrder(order.id)
        val history = orders.history(order.id)
        val address = orders.address(order.addressId)
        return TrackingView(
            order.id,
            order.id
                .toString()
                .takeLast(ORDER_NUMBER_DIGITS)
                .uppercase(),
            store.displayName,
            store.slug,
            store.logoUrl,
            order.status,
            headline(order.status),
            arrival(order),
            timeline(order, history),
            orders.lines(order.id).map { TrackingLine(it.name, it.packSize, it.quantity, it.total.paise) },
            order.items.paise,
            order.customerDeliveryFee.paise,
            order.expressFee.paise,
            order.total.paise,
            payment?.refundedPaise ?: 0,
            payment?.method,
            payment?.takeIf { it.status == PaymentStatus.CREATED && order.status == OrderStatus.PLACED }?.id,
            listOfNotNull(address.flat, address.building, address.landmark).joinToString(", "),
            order.instructions,
            orders.issues(order.id).map { TrackingIssue(it.kind, it.resolution, issueMessage(it.resolution), it.createdAt) },
            order.status.changeable && order.status != OrderStatus.PLACED,
            order.status !in setOf(OrderStatus.PLACED, OrderStatus.CANCELLED),
            if (order.status.changeable && order.status != OrderStatus.PLACED) rescheduleDates(order) else emptyList(),
        )
    }

    private fun rescheduleDates(order: OrderRow): List<LocalDate> {
        val zone = cities.city(order.cityId)?.timezone ?: return emptyList()
        val today = LocalDate.now(clock.withZone(zone))
        return (1L..RESCHEDULE_DAYS).map { today.plusDays(it) }.filter { it != order.slotDate }
    }

    private fun arrival(order: OrderRow): String {
        val zone = cities.city(order.cityId)?.timezone
        val today = zone?.let { LocalDate.now(clock.withZone(it)) }
        val day =
            when (order.slotDate) {
                today -> "today"
                today?.plusDays(1) -> "tomorrow"
                else -> "on ${order.slotDate.dayOfMonth} ${order.slotDate.month.name.take(
                    MONTH_LETTERS,
                ).lowercase().replaceFirstChar(Char::uppercase)}"
            }
        val window = TimeLabels.range(order.windowStart, order.windowEnd)
        return when (order.status) {
            OrderStatus.DELIVERED -> "Delivered"
            OrderStatus.CANCELLED -> "This order was cancelled"
            OrderStatus.PLACED -> "Complete the payment to confirm your order"
            else ->
                if (order.deliveryOption ==
                    DeliveryOption.EXPRESS
                ) {
                    "Express: arriving $day by ${TimeLabels.time(order.windowEnd)}"
                } else {
                    "Arriving $day, $window"
                }
        }
    }

    private fun timeline(
        order: OrderRow,
        history: List<com.microstock.orders.infrastructure.StatusEntry>,
    ): List<TimelineStep> {
        val reached = history.associate { it.status to it.at }
        val steps =
            listOf(
                OrderStatus.PAID to "Paid",
                OrderStatus.PACKED to "Packed",
                OrderStatus.PICKED_UP to "Picked up",
                OrderStatus.DELIVERED to "Delivered",
            )
        val progress = PROGRESS.indexOf(if (order.status == OrderStatus.RESCHEDULED) OrderStatus.PAID else order.status)
        val currentIndex = steps.indexOfLast { (status, _) -> PROGRESS.indexOf(status) <= progress }
        val active = order.status !in setOf(OrderStatus.PLACED, OrderStatus.CANCELLED)
        return steps.mapIndexed { index, (status, label) ->
            // Reached steps are done; the next one is what is happening now.
            val state =
                when {
                    index <= currentIndex -> "DONE"
                    active && index == currentIndex + 1 -> "CURRENT"
                    else -> "UPCOMING"
                }
            TimelineStep(status.name, label, state, reached[status])
        }
    }

    private fun headline(status: OrderStatus) =
        when (status) {
            OrderStatus.PLACED -> "Waiting for payment"
            OrderStatus.PAID, OrderStatus.ASSIGNED -> "Order confirmed"
            OrderStatus.PACKED -> "Packed and ready"
            OrderStatus.PICKED_UP -> "Out for delivery"
            OrderStatus.DELIVERED -> "Delivered"
            OrderStatus.CANCELLED -> "Cancelled"
            OrderStatus.FAILED_DELIVERY -> "We missed you"
            OrderStatus.RESCHEDULED -> "Rescheduled"
            OrderStatus.REFUNDED -> "Refunded"
        }

    private fun issueMessage(resolution: String) =
        when (resolution) {
            DELIVERY_FEE_REFUNDED -> "Sorry it was late. We've refunded your delivery fee."
            RESHIP -> "Sorry about that. A replacement is on its way."
            else -> "Thanks. We'll sort this out within 24 hours."
        }

    private companion object {
        const val OPS_REVIEW = "OPS_REVIEW"
        const val RESHIP = "RESHIP"
        const val DELIVERY_FEE_REFUNDED = "DELIVERY_FEE_REFUNDED"
        const val MAX_INSTRUCTIONS = 300
        const val ORDER_NUMBER_DIGITS = 6
        const val RESCHEDULE_DAYS = 3L
        const val MONTH_LETTERS = 3
        val PHOTO_TYPES = setOf("image/jpeg", "image/png", "image/webp")
        val PROGRESS =
            listOf(
                OrderStatus.PLACED,
                OrderStatus.PAID,
                OrderStatus.ASSIGNED,
                OrderStatus.PACKED,
                OrderStatus.PICKED_UP,
                OrderStatus.DELIVERED,
            )
    }
}
