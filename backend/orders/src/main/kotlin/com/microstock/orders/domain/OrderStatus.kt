// The order life cycle. Module: orders (module 4).

package com.microstock.orders.domain

/**
 * Order states from the handover: `PLACED` → `PAID` → `ASSIGNED` → `PACKED` → `PICKED_UP` →
 * `DELIVERED`, or `CANCELLED`, `FAILED_DELIVERY`, `RESCHEDULED`, `REFUNDED`.
 */
enum class OrderStatus {
    PLACED,
    PAID,
    ASSIGNED,
    PACKED,
    PICKED_UP,
    DELIVERED,
    CANCELLED,
    FAILED_DELIVERY,
    RESCHEDULED,
    REFUNDED,
    ;

    /** True when moving to [next] is a step the life cycle allows. */
    fun canMoveTo(next: OrderStatus): Boolean = next in (ALLOWED[this] ?: emptySet())

    /** True before a rider has the parcel: the customer may still reschedule or add instructions. */
    val changeable: Boolean get() = this in setOf(PLACED, PAID, ASSIGNED, PACKED, RESCHEDULED)

    private companion object {
        val ALLOWED: Map<OrderStatus, Set<OrderStatus>> =
            mapOf(
                PLACED to setOf(PAID, CANCELLED),
                PAID to setOf(ASSIGNED, CANCELLED, RESCHEDULED, REFUNDED),
                ASSIGNED to setOf(PACKED, CANCELLED, RESCHEDULED, REFUNDED),
                PACKED to setOf(PICKED_UP, RESCHEDULED, REFUNDED),
                RESCHEDULED to setOf(ASSIGNED, PACKED, CANCELLED, REFUNDED),
                PICKED_UP to setOf(DELIVERED, FAILED_DELIVERY),
                FAILED_DELIVERY to setOf(RESCHEDULED, REFUNDED),
                DELIVERED to setOf(REFUNDED),
            )
    }
}
