// Delivery slots: when each slot starts, when its trips are planned and when packing must be done.
// Module: dispatch (module 5). Rule: DSP-04.

package com.microstock.dispatch.application

import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.dispatch.infrastructure.SlotRow
import com.microstock.shared.api.ids.CityId
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Finds or creates slots and works out their deadlines. */
@Service
class SlotService(
    private val assignments: JdbcAssignments,
    private val context: DispatchContext,
) {
    /**
     * The slot for a date and window. DSP-04: a same-day slot is planned `dispatch.planLeadMinutes`
     * before it starts, which is also its pack deadline. An express order is planned as soon as it is
     * packed; it must be packed that same lead time before its window ends.
     */
    fun slotFor(
        cityId: CityId,
        date: LocalDate,
        windowStart: LocalTime,
        windowEnd: LocalTime,
        express: Boolean,
    ): SlotRow {
        val starts = context.startsAt(cityId, date, windowStart)
        val lead = context.planLead(cityId)
        val planAt =
            if (express) {
                maxOf(starts, context.startsAt(cityId, date, windowEnd).minus(lead))
            } else {
                starts.minus(lead)
            }
        return assignments.slot(cityId, date, windowStart, windowEnd, if (express) EXPRESS else SAME_DAY, starts, planAt)
    }

    /** DSP-04: the pack deadline of a slot (its planning time). */
    fun packDeadline(slot: SlotRow): Instant = slot.planAt

    companion object {
        /** Slot kind of the same-day window. */
        const val SAME_DAY = "SAME_DAY"

        /** Slot kind of an express window. */
        const val EXPRESS = "EXPRESS"
    }
}
