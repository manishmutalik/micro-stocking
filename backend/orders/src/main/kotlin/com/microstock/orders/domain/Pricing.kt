// How a Storefront order is priced: items, delivery fee (who pays it) and the express option.
// Module: orders (module 4). Rules: ORD-03, ORD-04, CAT-04, STF-03 (the backend is the only place money is computed).

package com.microstock.orders.domain

import com.microstock.shared.api.money.Money
import com.microstock.shared.api.money.sum
import com.microstock.shared.api.time.TimeWindow
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** The two delivery options of ORD-04. */
enum class DeliveryOption { SAME_DAY, EXPRESS }

/**
 * A brand's delivery-fee policy (CAT-04), as orders needs it.
 *
 * @property absorbAbove for [Kind.ABSORB_ABOVE]: the order value from which the brand pays delivery
 */
data class FeePolicy(
    val kind: Kind,
    val absorbAbove: Money? = null,
) {
    /** Who pays the delivery fee. */
    enum class Kind { PASS_TO_CUSTOMER, ABSORB, ABSORB_ABOVE }

    init {
        require((kind == Kind.ABSORB_ABOVE) == (absorbAbove != null)) { "Only ABSORB_ABOVE has a threshold" }
    }

    /** Parsing of the catalogue's stored policy code. */
    companion object {
        /** Builds a policy from the catalogue's code and threshold. */
        fun of(
            code: String,
            absorbAbove: Money?,
        ): FeePolicy {
            val kind = Kind.valueOf(code)
            return FeePolicy(kind, absorbAbove.takeIf { kind == Kind.ABSORB_ABOVE })
        }
    }
}

/**
 * The Business settings that price an order (all per city, ORD-05 snapshots them on the order).
 *
 * @property deliveryPerOrder `fees.deliveryPerOrder`
 * @property expressFee `delivery.expressFee`
 * @property smallOrderThreshold `delivery.smallOrderThreshold`
 */
data class PricingSettings(
    val deliveryPerOrder: Money,
    val expressFee: Money,
    val smallOrderThreshold: Money,
)

/** One priced cart line. */
data class PricedLine(
    val unitPrice: Money,
    val quantity: Int,
) {
    /** Unit price times quantity. */
    val total: Money get() = unitPrice * quantity
}

/**
 * The money of one order.
 *
 * @property customerDeliveryFee the part of `fees.deliveryPerOrder` the customer pays
 * @property brandDeliveryFee the part the brand pays (charged on its statement in step 8)
 * @property expressFee `delivery.expressFee` when express was chosen, otherwise zero
 * @property freeDeliveryFrom the order value from which the customer pays no delivery fee, or null if never
 */
data class Price(
    val items: Money,
    val customerDeliveryFee: Money,
    val brandDeliveryFee: Money,
    val expressFee: Money,
    val freeDeliveryFrom: Money?,
) {
    /** What the customer pays. */
    val total: Money get() = items + customerDeliveryFee + expressFee
}

/** Pricing rules. */
object Pricing {
    /**
     * Prices [lines] for [option].
     *
     * ORD-03: the delivery fee is `fees.deliveryPerOrder`; who pays follows the brand's policy (CAT-04),
     * and an order under `delivery.smallOrderThreshold` always shows a customer delivery fee.
     * TODO(step 5): DSP-05 waives that when the order is combined into one drop with another.
     * ORD-04: express adds `delivery.expressFee`, paid by the customer.
     */
    fun price(
        lines: List<PricedLine>,
        policy: FeePolicy,
        settings: PricingSettings,
        option: DeliveryOption,
    ): Price {
        val items = lines.map { it.total }.sum()
        val freeFrom =
            when (policy.kind) {
                FeePolicy.Kind.PASS_TO_CUSTOMER -> null
                FeePolicy.Kind.ABSORB -> settings.smallOrderThreshold
                FeePolicy.Kind.ABSORB_ABOVE -> maxOf(requireNotNull(policy.absorbAbove), settings.smallOrderThreshold)
            }
        val customerPays = freeFrom == null || items < freeFrom
        val customerFee = if (customerPays) settings.deliveryPerOrder else Money.ZERO
        val express = if (option == DeliveryOption.EXPRESS) settings.expressFee else Money.ZERO
        return Price(items, customerFee, settings.deliveryPerOrder - customerFee, express, freeFrom)
    }

    /**
     * The same-day slot (`delivery.sameDayWindow`) an order placed at [now] gets: today's window if the
     * order comes before the cut-off, otherwise tomorrow's. ORD-04 / DSP-04: the cut-off is the window
     * start minus [planLead] (`dispatch.planLeadMinutes`), when trips are planned and packing must be done.
     */
    fun sameDaySlot(
        now: ZonedDateTime,
        window: TimeWindow,
        planLead: Duration = Duration.ZERO,
    ): Slot {
        val today = now.toLocalDate()
        val cutOff = window.start.minus(planLead)
        // A lead time reaching back past midnight leaves no same-day ordering time: next day it is.
        val wrapsPastMidnight = cutOff.isAfter(window.start)
        val date = if (!wrapsPastMidnight && now.toLocalTime().isBefore(cutOff)) today else today.plusDays(1)
        return Slot(date, window, if (date == today) "Today" else "Tomorrow")
    }

    /**
     * A delivery slot.
     *
     * @property dayLabel "Today" or "Tomorrow"
     */
    data class Slot(
        val date: LocalDate,
        val window: TimeWindow,
        val dayLabel: String,
    ) {
        /** E.g. "Today, 6–9 pm". */
        val label: String get() = "$dayLabel, ${TimeLabels.range(window.start, window.end)}"
    }
}

/** 12-hour time labels in the house style ("6–9 pm", "11 am–2 pm", "6:30–9 pm"). */
object TimeLabels {
    /** A time range, sharing "am"/"pm" when both ends have the same one. */
    fun range(
        start: LocalTime,
        end: LocalTime,
    ): String {
        val sameHalf = (start.hour < NOON) == (end.hour < NOON)
        return if (sameHalf) "${clock(start)}–${clock(end)} ${half(end)}" else "${clock(start)} ${half(start)}–${clock(end)} ${half(end)}"
    }

    /** One time, e.g. "8:15 pm". */
    fun time(time: LocalTime): String = "${clock(time)} ${half(time)}"

    private fun clock(time: LocalTime): String {
        val hour = (time.hour % NOON).let { if (it == 0) NOON else it }
        return if (time.minute == 0) "$hour" else "$hour:${time.minute.toString().padStart(2, '0')}"
    }

    private fun half(time: LocalTime) = if (time.hour < NOON) "am" else "pm"

    private const val NOON = 12
}
