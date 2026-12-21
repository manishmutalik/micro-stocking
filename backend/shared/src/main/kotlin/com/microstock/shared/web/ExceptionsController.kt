// REST API for the ops console `exceptions` feature (design O1). Module: shared (module 0).
// Rules: OPS-01 (resolving needs a reason, audited), OPS-03 (ordered by urgency).
// One-click fixes (reassign, rebook, refund) live in the owning modules' endpoints; each of them
// closes the matching entry itself. This controller lists the inbox and closes entries by hand.

package com.microstock.shared.web

import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.OpsExceptionView
import com.microstock.shared.api.ids.CityId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * The inbox: open entries in OPS-03 order, plus the latest resolved ones.
 *
 * @property open open entries, due soonest first
 * @property resolved the most recently resolved entries
 */
data class ExceptionsInboxView(
    val open: List<OpsExceptionView>,
    val resolved: List<OpsExceptionView>,
)

/** Body of `POST /exceptions/{id}/resolve`: how it was resolved (OPS-01). */
data class ResolveExceptionBody(
    @field:NotBlank(message = "Please say how this was resolved.")
    val reason: String,
)

/** Lists and resolves inbox entries (ops and admin). */
@RestController
@RequestMapping("/api/v1/exceptions")
@PreAuthorize("hasRole('OPS')")
class ExceptionsController(
    private val inbox: ExceptionsInbox,
) {
    /** OPS-03: the open entries of [cityId] (all cities when absent), most urgent first. */
    @GetMapping
    fun list(
        @RequestParam(required = false) cityId: UUID?,
    ): ExceptionsInboxView {
        val city = cityId?.let(::CityId)
        return ExceptionsInboxView(inbox.open(city), inbox.recentlyResolved(city, RECENT_RESOLVED))
    }

    /** One entry. @throws NotFoundException if there is none */
    @GetMapping("/{id}")
    fun get(
        @PathVariable id: UUID,
    ): OpsExceptionView = inbox.find(id) ?: throw NotFoundException("Exception", id)

    /** OPS-01: closes an entry with the reason given; written to the audit log. */
    @PostMapping("/{id}/resolve")
    fun resolve(
        @PathVariable id: UUID,
        @Valid @RequestBody body: ResolveExceptionBody,
    ): OpsExceptionView = inbox.resolve(id, body.reason, CurrentUser.require().auditLabel())

    private companion object {
        const val RECENT_RESOLVED = 20
    }
}
