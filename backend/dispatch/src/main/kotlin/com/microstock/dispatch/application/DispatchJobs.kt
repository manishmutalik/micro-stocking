// Scheduled dispatch work. Module: dispatch (module 5). Rules: DSP-03 (missed pack deadline → next
// candidate), DSP-04 (plan each slot `dispatch.planLeadMinutes` before it starts).

package com.microstock.dispatch.application

import com.microstock.dispatch.api.DISPATCH_MODULE
import com.microstock.dispatch.api.PackDeadlineMissed
import com.microstock.dispatch.infrastructure.JdbcAssignments
import com.microstock.shared.api.events.EventOutbox
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** One minute's dispatch housekeeping, each step in its own transaction. */
@Component
class DispatchJobs(
    private val steps: DispatchJobSteps,
    private val assignments: JdbcAssignments,
    private val context: DispatchContext,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Runs every minute (and on demand in tests). Returns how many parts and slots were handled. */
    @Scheduled(fixedDelayString = "\${microstock.dispatch.job-interval:60s}")
    fun run(): Int {
        val now = context.now()
        val missed = assignments.missedDeadlines(now)
        missed.forEach { steps.deadlineMissed(it.id) }
        val due = assignments.slotsDueForPlanning(now)
        due.forEach { steps.planSlot(it.id) }
        if (missed.isNotEmpty() ||
            due.isNotEmpty()
        ) {
            log.info("Dispatch: {} missed pack deadline(s), {} slot(s) planned", missed.size, due.size)
        }
        return missed.size + due.size
    }
}

/** The transactional steps of [DispatchJobs]. */
@Component
class DispatchJobSteps(
    private val assignments: JdbcAssignments,
    private val reassigner: Reassigner,
    private val trips: TripService,
    private val outbox: EventOutbox,
) {
    /** DSP-03: the stockist missed the pack deadline; the part goes to the next candidate (or to ops). */
    @Transactional
    fun deadlineMissed(id: java.util.UUID) {
        val row = assignments.find(id, forUpdate = true) ?: return
        if (row.status != com.microstock.dispatch.domain.AssignmentStatus.ASSIGNED || row.deadlineMissed) return
        assignments.markDeadlineMissed(id)
        val moved = reassigner.reassign(row.copy(deadlineMissed = true), "Pack deadline missed", deadlineMissed = true)
        // Notifications reminds the stockist; the customer hears only if nobody could take it (AssignmentFailed).
        outbox.append(
            DISPATCH_MODULE,
            PackDeadlineMissed(row.orderId, row.brandId, row.stockistId, row.packDeadline, moved != null, row.cityId),
        )
    }

    /** DSP-04: plans a slot whose planning time has come. */
    @Transactional
    fun planSlot(id: java.util.UUID) {
        trips.planSlot(id)
    }
}
