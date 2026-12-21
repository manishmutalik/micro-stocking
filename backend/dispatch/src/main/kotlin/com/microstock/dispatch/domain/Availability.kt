// A stockist's packing availability. Module: dispatch (module 5). Rule: DSP-01 (only stockists available
// for the slot, with capacity left, get orders).

package com.microstock.dispatch.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * When a stockist can pack (stockist app `availability`, design K5).
 *
 * @property days the weekdays they pack
 * @property packFrom start of their packing hours
 * @property packUntil end of their packing hours
 * @property maxOrdersPerSlot most orders they take for one delivery slot
 * @property leaveFrom first day of leave, if any
 * @property leaveUntil last day of leave (inclusive)
 */
data class Availability(
    val days: Set<DayOfWeek>,
    val packFrom: LocalTime,
    val packUntil: LocalTime,
    val maxOrdersPerSlot: Int,
    val leaveFrom: LocalDate?,
    val leaveUntil: LocalDate?,
) {
    init {
        require(maxOrdersPerSlot >= 0) { "Orders per slot can't be negative" }
        require(packFrom.isBefore(packUntil)) { "Packing must end after it starts" }
        require(leaveFrom == null || leaveUntil == null || !leaveUntil.isBefore(leaveFrom)) { "Leave must end after it starts" }
    }

    /** DSP-01: true when they pack on [date] (a packing day, not on leave). */
    fun availableOn(date: LocalDate): Boolean = date.dayOfWeek in days && !onLeave(date)

    /** True when [date] falls in their leave. */
    fun onLeave(date: LocalDate): Boolean =
        leaveFrom != null && !date.isBefore(leaveFrom) && (leaveUntil == null || !date.isAfter(leaveUntil))

    /** DSP-01: true when they can take one more order in a slot that already has [assigned] of theirs. */
    fun hasCapacity(assigned: Int): Boolean = assigned < maxOrdersPerSlot

    companion object {
        /**
         * For a stockist who never set availability: every day, the whole day, with the default capacity
         * `dispatch.defaultMaxOrdersPerSlot` (Business settings).
         */
        fun default(maxOrdersPerSlot: Int) =
            Availability(DayOfWeek.entries.toSet(), LocalTime.MIN, LocalTime.MIDNIGHT.minusMinutes(1), maxOrdersPerSlot, null, null)
    }
}
