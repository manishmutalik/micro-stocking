// Shelf-life rules for receiving and dispatch. Module: inventory (module 3). Rules: INV-02, INV-07.
// The minimums come from Business settings (`shelfLife.minMonthsAtReceiving`, `shelfLife.minDaysAtDispatch`);
// callers pass them in, so these functions hold no numbers of their own.

package com.microstock.inventory.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Pure shelf-life checks. */
object ShelfLife {
    /** INV-02: the earliest expiry date that may be received on [receivedOn]. */
    fun minExpiryAtInbound(
        receivedOn: LocalDate,
        minMonthsAtInbound: Int,
    ): LocalDate = receivedOn.plusMonths(minMonthsAtInbound.toLong())

    /** INV-02: true if stock expiring on [expiry] must be refused when received on [receivedOn]. */
    fun refusedAtInbound(
        expiry: LocalDate,
        receivedOn: LocalDate,
        minMonthsAtInbound: Int,
    ): Boolean = expiry.isBefore(minExpiryAtInbound(receivedOn, minMonthsAtInbound))

    /** Whole days from [today] until [expiry] (negative once expired). */
    fun daysLeft(
        expiry: LocalDate,
        today: LocalDate,
    ): Long = ChronoUnit.DAYS.between(today, expiry)

    /** INV-07: a unit with under [minDaysAtDispatch] days left is never picked or sold. */
    fun sellable(
        expiry: LocalDate,
        today: LocalDate,
        minDaysAtDispatch: Int,
    ): Boolean = daysLeft(expiry, today) >= minDaysAtDispatch
}
