// A daily time window such as the same-day delivery window 18:00–21:00.
// Module: shared (module 0). Used by setting `delivery.sameDayWindow`.

package com.microstock.shared.api.time

import java.time.LocalTime

/**
 * A window of time within one day, written as `HH:mm-HH:mm` in settings.
 *
 * @property start first minute of the window (inclusive)
 * @property end end of the window (exclusive); must be after [start]
 * @throws IllegalArgumentException if [end] is not after [start]
 */
data class TimeWindow(
    val start: LocalTime,
    val end: LocalTime,
) {
    init {
        require(end.isAfter(start)) { "A time window must end after it starts: $start-$end" }
    }

    /** True when [time] falls inside the window. */
    operator fun contains(time: LocalTime): Boolean = !time.isBefore(start) && time.isBefore(end)

    /** The settings text form, for example `18:00-21:00`. */
    override fun toString(): String = "$start-$end"

    companion object {
        /** Parses `HH:mm-HH:mm`. @throws IllegalArgumentException if the text is malformed. */
        fun parse(text: String): TimeWindow {
            val parts = text.split("-").map { it.trim() }
            require(parts.size == 2) { "Expected HH:mm-HH:mm, got '$text'" }
            return TimeWindow(LocalTime.parse(parts[0]), LocalTime.parse(parts[1]))
        }
    }
}
