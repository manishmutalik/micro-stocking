// The ops exceptions inbox: one list of everything that needs a person (handover module 12,
// feature `exceptions`). Module: shared (module 0). Rules: OPS-01 (resolving needs a reason and is
// audited), OPS-03 (ordered by urgency: deliveries due in the current slot first).

package com.microstock.shared.api.exceptions

import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import java.time.Instant
import java.util.UUID

/** What went wrong. Each kind is raised by one module. */
enum class ExceptionKind(
    val label: String,
) {
    /** Dispatch: no stockist can fill a paid order (DSP-02, DSP-03). */
    ASSIGNMENT_FAILED("Assignment failed"),

    /** Dispatch: a stockist missed the pack deadline and nobody else could take the order (DSP-03). */
    PACK_DEADLINE_MISSED("Pack deadline missed"),

    /** Delivery: the carrier couldn't deliver (DLV-04). */
    DELIVERY_FAILED("Delivery failed"),

    /** Inventory: a delivery arrived short or damaged, or a count found a difference (INV-08). */
    STOCK_MISMATCH("Stock mismatch"),

    /** Orders: a customer issue that ORD-07 can't fix automatically. */
    CUSTOMER_ISSUE("Customer issue"),

    /** Shopify integration (build step 7). */
    SHOPIFY_SYNC("Shopify sync"),
}

/**
 * A problem to put in the inbox.
 *
 * @property referenceType kind of record it is about, e.g. `Order`; with [referenceId] it identifies the
 *   problem, so raising it again updates the open entry instead of adding a second one
 * @property dueAt when the customer's delivery is due (OPS-03 ordering); null when not tied to a delivery
 * @property suggestedAction a code the ops console turns into the one-click fix, e.g. `REASSIGN`
 * @property suggestedLabel the fix in words, e.g. "Reassign to Meera"
 * @property data extra facts the fix needs (IDs, amounts), shown to ops as details
 */
data class NewException(
    val cityId: CityId,
    val kind: ExceptionKind,
    val module: String,
    val referenceType: String,
    val referenceId: String,
    val orderId: OrderId?,
    val title: String,
    val detail: String,
    val dueAt: Instant?,
    val suggestedAction: String,
    val suggestedLabel: String,
    val data: Map<String, Any?> = emptyMap(),
)

/** An inbox entry as the ops console shows it. */
data class OpsExceptionView(
    val id: UUID,
    val cityId: CityId,
    val kind: ExceptionKind,
    val kindLabel: String,
    val status: String,
    val module: String,
    val referenceType: String,
    val referenceId: String,
    val orderId: OrderId?,
    val title: String,
    val detail: String,
    val dueAt: Instant?,
    val suggestedAction: String,
    val suggestedLabel: String,
    val data: Map<String, Any?>,
    val createdAt: Instant,
    val resolvedAt: Instant?,
    val resolvedBy: String?,
    val resolution: String?,
)

/**
 * Raises and resolves inbox entries. Calls join the caller's database transaction, so an entry exists
 * exactly when the change that caused it is committed.
 */
interface ExceptionsInbox {
    /** Opens an entry, or refreshes the open one for the same kind and reference. Returns its ID. */
    fun raise(exception: NewException): UUID

    /**
     * Resolves every open entry of [kinds] about ([referenceType], [referenceId]), for example when a
     * reassignment fixes a failed assignment. Writes the audit log (OPS-01). Returns how many closed.
     */
    fun resolveFor(
        kinds: Set<ExceptionKind>,
        referenceType: String,
        referenceId: String,
        resolution: String,
        actor: String,
    ): Int

    /**
     * Resolves one entry by hand (OPS-01: [resolution] is the reason, written to the audit log).
     *
     * @throws com.microstock.shared.api.errors.NotFoundException if there is no such entry
     * @throws com.microstock.shared.api.errors.ValidationException if [resolution] is blank
     */
    fun resolve(
        id: UUID,
        resolution: String,
        actor: String,
    ): OpsExceptionView

    /** One entry, or null. */
    fun find(id: UUID): OpsExceptionView?

    /** OPS-03: open entries of a city, due soonest first, then oldest first. */
    fun open(cityId: CityId?): List<OpsExceptionView>

    /** Recently resolved entries of a city, newest first. */
    fun recentlyResolved(
        cityId: CityId?,
        limit: Int,
    ): List<OpsExceptionView>

    /** Every entry (open or resolved) about one order, oldest first. */
    fun forOrder(orderId: OrderId): List<OpsExceptionView>
}
