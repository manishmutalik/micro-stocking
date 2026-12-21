// The life of one assignment (order part → stockist). Module: dispatch (module 5). Rules: DSP-01, DSP-03.

package com.microstock.dispatch.domain

/**
 * Assignment states.
 *
 * `PROVISIONAL` (chosen at checkout, stock held, payment pending) → `ASSIGNED` (order paid) →
 * `PACKED`; or `REASSIGNED` (moved to another stockist, DSP-03), `CANCELLED` (order cancelled) or
 * `FAILED` (nobody can take it; waiting for ops, DSP-02/03).
 */
enum class AssignmentStatus {
    PROVISIONAL,
    ASSIGNED,
    PACKED,
    REASSIGNED,
    CANCELLED,
    FAILED,
    ;

    /** True while this row is the live assignment for its order part. */
    val live: Boolean get() = this in setOf(PROVISIONAL, ASSIGNED, PACKED, FAILED)

    /** True while it counts against the stockist's capacity and monthly share (DSP-01). */
    val counts: Boolean get() = this in setOf(PROVISIONAL, ASSIGNED, PACKED)
}

/** Trip states: planned by dispatch, then moved on by the delivery module. */
enum class TripStatus { PLANNED, BOOKED, PICKED_UP, DELIVERED, FAILED, CANCELLED }
