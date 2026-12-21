// Append-only record of who changed what and when. Module: shared (module 0).
// Rules: OPS-01 (stock, money, settings and approval changes carry a reason), IDN-04 (document views).

package com.microstock.shared.api.audit

import com.microstock.shared.api.ids.AuditEntryId
import com.microstock.shared.api.ids.CityId

/** Writes audit entries. Entries can never be edited or deleted (enforced by a database trigger). */
interface AuditLog {
    /**
     * Records [entry] in the caller's transaction, so the entry exists only if the change commits.
     *
     * @return the new entry's ID
     */
    fun record(entry: AuditEntry): AuditEntryId
}

/** What kind of change an audit entry is about. */
enum class AuditCategory { STOCK, MONEY, SETTINGS, APPROVALS, ACCESS, OPERATIONS }

/**
 * One audit entry.
 *
 * @property category the area of the change
 * @property action short verb phrase, e.g. `setting.updated`
 * @property entityType kind of record changed, e.g. `Setting`
 * @property entityId ID or key of the record
 * @property actor who did it (`user:<id>(roles)` or `system:<job>`)
 * @property reason why, required for ops actions (OPS-01)
 * @property before value before the change (serialised to JSON), null for creations
 * @property after value after the change, null for deletions and views
 * @property requestId request that caused it, for tracing
 */
data class AuditEntry(
    val category: AuditCategory,
    val action: String,
    val entityType: String,
    val entityId: String,
    val actor: String,
    val cityId: CityId? = null,
    val reason: String? = null,
    val before: Any? = null,
    val after: Any? = null,
    val requestId: String? = null,
)
