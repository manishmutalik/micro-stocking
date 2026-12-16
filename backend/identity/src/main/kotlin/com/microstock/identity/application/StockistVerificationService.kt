// Ops review of stockist applications: decide each check, approve, reject, suspend, reactivate,
// and view documents. Module: identity (module 1). Rules: IDN-02, IDN-04, OPS-01.

package com.microstock.identity.application

import com.microstock.identity.api.IDENTITY_MODULE
import com.microstock.identity.api.StockistApproved
import com.microstock.identity.api.StockistCheck
import com.microstock.identity.api.StockistReactivated
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.api.StockistSuspended
import com.microstock.identity.domain.CheckStatus
import com.microstock.identity.domain.StockistVerification
import com.microstock.identity.infrastructure.JdbcStockists
import com.microstock.identity.infrastructure.StockistRow
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.geo.AreaLocator
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/** What ops decide in `PATCH /stockists/{id}/verification`. */
enum class VerificationDecision { APPROVE, REJECT, SUSPEND, REACTIVATE }

/** A decrypted document, ready to stream to an authorised viewer. */
class DocumentContent(
    val fileName: String,
    val contentType: String,
    val bytes: ByteArray,
)

/** Ops-side use cases. Every decision needs a reason and is audited (OPS-01). */
@Service
class StockistVerificationService(
    private val stockists: JdbcStockists,
    private val areas: AreaLocator,
    private val cipher: DocumentCipher,
    private val outbox: EventOutbox,
    private val audit: AuditLog,
    private val clock: Clock,
) {
    /** The approvals queue: applications in [statuses], oldest first, with their checks. */
    @Transactional(readOnly = true)
    fun queue(statuses: Collection<StockistStatus>): List<StockistApplicationView> {
        val areaNames = mutableMapOf<Any, String?>()
        return stockists.listByStatus(statuses).map { row ->
            applicationView(row, stockists.documents(row.id), areaNames.getOrPut(row.areaId) { areas.area(row.areaId)?.name })
        }
    }

    /**
     * Applies one ops decision.
     *
     * - With [check]: approves or rejects that one document (`APPROVE`/`REJECT` only).
     * - Without: `APPROVE` approves the stockist, which IDN-02 allows only when all five checks are
     *   approved; `REJECT` turns the application down; `SUSPEND`/`REACTIVATE` stop or restart an
     *   approved stockist.
     *
     * @param reason why (OPS-01); written to the audit log and, for rejections, shown to the stockist
     * @throws ValidationException if the reason is blank or the decision doesn't fit
     * @throws DomainException with CHECKS_INCOMPLETE if approval is attempted before every check passed
     * @throws DomainException with CONFLICT if the stockist's status doesn't allow the decision
     */
    @Transactional
    fun decide(
        stockistId: StockistId,
        check: StockistCheck?,
        decision: VerificationDecision,
        reason: String,
        actor: AuthenticatedUser,
    ): StockistApplicationView {
        if (reason.isBlank()) throw ValidationException("Please give a reason for this decision.", mapOf("field" to "reason"))
        val row = stockists.findForUpdate(stockistId) ?: throw NotFoundException("Stockist", stockistId)
        if (check != null) decideCheck(row, check, decision, reason, actor) else decideStockist(row, decision, reason, actor)
        val updated = requireNotNull(stockists.find(stockistId))
        return applicationView(updated, stockists.documents(stockistId), areas.area(updated.areaId)?.name)
    }

    /**
     * Decrypts one document for an authorised viewer: ops, or the stockist themselves.
     * IDN-04: every view is written to the audit log, whoever the viewer is.
     *
     * @throws NotFoundException if the stockist or document doesn't exist, or the caller may not see it (IDN-03)
     */
    @Transactional
    fun viewDocument(
        stockistId: StockistId,
        check: StockistCheck,
        viewer: AuthenticatedUser,
    ): DocumentContent {
        val row = stockists.find(stockistId)
        if (row == null || !viewer.canAccessStockist(stockistId)) throw NotFoundException("Stockist", stockistId)
        val stored = stockists.documentContent(stockistId, check) ?: throw NotFoundException("Document", "$stockistId/$check")
        audit.record(
            AuditEntry(
                category = AuditCategory.ACCESS,
                action = "stockist.document.viewed",
                entityType = "StockistDocument",
                entityId = "$stockistId/$check",
                actor = viewer.auditLabel(),
                cityId = row.cityId,
            ),
        )
        return DocumentContent(stored.fileName, stored.contentType, cipher.decrypt(stored.encrypted))
    }

    private fun decideCheck(
        row: StockistRow,
        check: StockistCheck,
        decision: VerificationDecision,
        reason: String,
        actor: AuthenticatedUser,
    ) {
        val status =
            when (decision) {
                VerificationDecision.APPROVE -> CheckStatus.APPROVED
                VerificationDecision.REJECT -> CheckStatus.REJECTED
                else -> throw ValidationException("A single check can only be approved or rejected.")
            }
        requireStatus(row, StockistStatus.APPLIED)
        val before = stockists.documents(row.id).firstOrNull { it.check == check }?.status
        if (!stockists.reviewDocument(row.id, check, status, reason.trim(), actor.auditLabel(), Instant.now(clock))) {
            throw DomainException(ErrorCode.CONFLICT, "No ${check.label} has been uploaded yet.")
        }
        audit(
            row,
            "stockist.check.${status.name.lowercase()}",
            actor,
            reason,
            mapOf("check" to check, "status" to before),
            mapOf(
                "check" to check,
                "status" to status,
            ),
        )
    }

    private fun decideStockist(
        row: StockistRow,
        decision: VerificationDecision,
        reason: String,
        actor: AuthenticatedUser,
    ) {
        val now = Instant.now(clock)
        val newStatus =
            when (decision) {
                VerificationDecision.APPROVE -> {
                    requireStatus(row, StockistStatus.APPLIED)
                    approve(row, now)
                    StockistStatus.APPROVED
                }
                VerificationDecision.REJECT -> {
                    requireStatus(row, StockistStatus.APPLIED)
                    stockists.updateStatus(row.id, StockistStatus.REJECTED, reason.trim(), null)
                    StockistStatus.REJECTED
                }
                VerificationDecision.SUSPEND -> {
                    requireStatus(row, StockistStatus.APPROVED)
                    stockists.updateStatus(row.id, StockistStatus.SUSPENDED, reason.trim(), null)
                    outbox.append(IDENTITY_MODULE, StockistSuspended(row.id, reason.trim(), row.cityId))
                    StockistStatus.SUSPENDED
                }
                VerificationDecision.REACTIVATE -> {
                    requireStatus(row, StockistStatus.SUSPENDED)
                    stockists.updateStatus(row.id, StockistStatus.APPROVED, null, null)
                    outbox.append(IDENTITY_MODULE, StockistReactivated(row.id, row.cityId))
                    StockistStatus.APPROVED
                }
            }
        audit(row, "stockist.${decision.name.lowercase()}", actor, reason, mapOf("status" to row.status), mapOf("status" to newStatus))
    }

    // IDN-02: a stockist can't be assigned stock or orders until every check is approved, so the
    // approval itself is refused until then.
    private fun approve(
        row: StockistRow,
        now: Instant,
    ) {
        val verification = StockistVerification(stockists.documents(row.id).associate { it.check to it.status })
        if (!verification.canApprove) {
            throw DomainException(
                IdentityErrors.CHECKS_INCOMPLETE,
                "All five checks must be approved first. Still open: ${verification.outstanding.joinToString { it.label }}.",
                mapOf("outstanding" to verification.outstanding),
            )
        }
        stockists.updateStatus(row.id, StockistStatus.APPROVED, null, now)
        outbox.append(IDENTITY_MODULE, StockistApproved(row.id, row.areaId, row.cityId))
    }

    private fun requireStatus(
        row: StockistRow,
        expected: StockistStatus,
    ) {
        if (row.status != expected) {
            throw DomainException(
                ErrorCode.CONFLICT,
                "This stockist is ${row.status.name.lowercase()}, so this decision isn't possible.",
                mapOf("status" to row.status),
            )
        }
    }

    // OPS-01: every approval change carries a reason and goes to the audit log.
    private fun audit(
        row: StockistRow,
        action: String,
        actor: AuthenticatedUser,
        reason: String,
        before: Any?,
        after: Any?,
    ) {
        audit.record(
            AuditEntry(
                AuditCategory.APPROVALS,
                action,
                "Stockist",
                row.id.toString(),
                actor.auditLabel(),
                row.cityId,
                reason.trim(),
                before,
                after,
            ),
        )
    }
}
