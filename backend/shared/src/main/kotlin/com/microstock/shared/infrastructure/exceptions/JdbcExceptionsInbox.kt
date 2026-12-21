// Stores the ops exceptions inbox in the `ops_exceptions` table. Module: shared (module 0).
// Rules: OPS-01 (resolutions carry a reason and are audited), OPS-03 (due soonest first).

package com.microstock.shared.infrastructure.exceptions

import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.exceptions.ExceptionKind
import com.microstock.shared.api.exceptions.ExceptionsInbox
import com.microstock.shared.api.exceptions.NewException
import com.microstock.shared.api.exceptions.OpsExceptionView
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.sql.Timestamp
import java.util.UUID

/** [ExceptionsInbox] backed by Postgres. */
@Component
class JdbcExceptionsInbox(
    private val jdbc: JdbcClient,
    private val audit: AuditLog,
    private val objectMapper: ObjectMapper,
) : ExceptionsInbox {
    // MANDATORY: an entry must commit or roll back with the change that raised it.
    @Transactional(propagation = Propagation.MANDATORY)
    @Suppress("LongMethod") // one upsert with a parameter per column
    override fun raise(exception: NewException): UUID {
        val existing =
            jdbc
                .sql(
                    """
                    SELECT id FROM ops_exceptions
                    WHERE kind = :kind AND reference_type = :type AND reference_id = :ref AND status = 'OPEN' FOR UPDATE
                    """.trimIndent(),
                ).param("kind", exception.kind.name)
                .param("type", exception.referenceType)
                .param("ref", exception.referenceId)
                .query(UUID::class.java)
                .optional()
                .orElse(null)
        val id = existing ?: UuidV7.next()
        val sql =
            if (existing == null) {
                """
                INSERT INTO ops_exceptions (id, city_id, kind, status, module, reference_type, reference_id, order_id, title,
                                            detail, due_at, suggested_action, suggested_label, data)
                VALUES (:id, :cityId, :kind, 'OPEN', :module, :type, :ref, :orderId, :title, :detail, :dueAt, :action,
                        :label, CAST(:data AS jsonb))
                """.trimIndent()
            } else {
                """
                UPDATE ops_exceptions SET title = :title, detail = :detail, due_at = :dueAt, suggested_action = :action,
                    suggested_label = :label, data = CAST(:data AS jsonb), order_id = coalesce(:orderId, order_id)
                WHERE id = :id
                """.trimIndent()
            }
        jdbc
            .sql(sql)
            .param("id", id)
            .param("cityId", exception.cityId.value)
            .param("kind", exception.kind.name)
            .param("module", exception.module)
            .param("type", exception.referenceType)
            .param("ref", exception.referenceId)
            .param("orderId", exception.orderId?.value)
            .param("title", exception.title)
            .param("detail", exception.detail)
            .param("dueAt", exception.dueAt?.let(Timestamp::from))
            .param("action", exception.suggestedAction)
            .param("label", exception.suggestedLabel)
            .param("data", objectMapper.writeValueAsString(exception.data))
            .update()
        return id
    }

    @Transactional(propagation = Propagation.MANDATORY)
    override fun resolveFor(
        kinds: Set<ExceptionKind>,
        referenceType: String,
        referenceId: String,
        resolution: String,
        actor: String,
    ): Int {
        if (kinds.isEmpty()) return 0
        val ids =
            jdbc
                .sql(
                    """
                    SELECT id FROM ops_exceptions
                    WHERE status = 'OPEN' AND kind IN (:kinds) AND reference_type = :type AND reference_id = :ref FOR UPDATE
                    """.trimIndent(),
                ).param("kinds", kinds.map { it.name })
                .param("type", referenceType)
                .param("ref", referenceId)
                .query { rs, _ -> rs.getObject("id", UUID::class.java) }
                .list()
        ids.forEach { close(it, resolution, actor) }
        return ids.size
    }

    @Transactional
    override fun resolve(
        id: UUID,
        resolution: String,
        actor: String,
    ): OpsExceptionView {
        if (resolution.isBlank()) throw ValidationException("Please say how this was resolved.", mapOf("field" to "reason"))
        val current = find(id) ?: throw NotFoundException("Exception", id)
        if (current.status == "OPEN") close(id, resolution.trim(), actor)
        return requireNotNull(find(id))
    }

    override fun find(id: UUID): OpsExceptionView? =
        jdbc
            .sql("SELECT * FROM ops_exceptions WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> view(rs) }
            .optional()
            .orElse(null)

    // OPS-03: deliveries due soonest come first; entries with no due time (not tied to a delivery)
    // follow, oldest first.
    override fun open(cityId: CityId?): List<OpsExceptionView> =
        jdbc
            .sql(
                """
                SELECT * FROM ops_exceptions
                WHERE status = 'OPEN' AND (CAST(:cityId AS uuid) IS NULL OR city_id = :cityId)
                ORDER BY due_at ASC NULLS LAST, created_at ASC
                """.trimIndent(),
            ).param("cityId", cityId?.value)
            .query { rs, _ -> view(rs) }
            .list()

    override fun recentlyResolved(
        cityId: CityId?,
        limit: Int,
    ): List<OpsExceptionView> =
        jdbc
            .sql(
                """
                SELECT * FROM ops_exceptions
                WHERE status = 'RESOLVED' AND (CAST(:cityId AS uuid) IS NULL OR city_id = :cityId)
                ORDER BY resolved_at DESC LIMIT :limit
                """.trimIndent(),
            ).param("cityId", cityId?.value)
            .param("limit", limit)
            .query { rs, _ -> view(rs) }
            .list()

    override fun forOrder(orderId: OrderId): List<OpsExceptionView> =
        jdbc
            .sql("SELECT * FROM ops_exceptions WHERE order_id = :orderId ORDER BY created_at")
            .param("orderId", orderId.value)
            .query { rs, _ -> view(rs) }
            .list()

    // OPS-01: every resolution is written to the audit log with its reason.
    private fun close(
        id: UUID,
        resolution: String,
        actor: String,
    ) {
        val row = requireNotNull(find(id))
        jdbc
            .sql(
                """
                UPDATE ops_exceptions SET status = 'RESOLVED', resolved_at = now(), resolved_by = :actor, resolution = :resolution
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("actor", actor)
            .param("resolution", resolution)
            .update()
        audit.record(
            AuditEntry(
                AuditCategory.OPERATIONS,
                "exception.resolved",
                "OpsException",
                id.toString(),
                actor,
                row.cityId,
                resolution,
                before = mapOf("kind" to row.kind.name, "reference" to "${row.referenceType}:${row.referenceId}"),
            ),
        )
    }

    private fun view(rs: ResultSet): OpsExceptionView {
        val kind = ExceptionKind.valueOf(rs.getString("kind"))

        @Suppress("UNCHECKED_CAST")
        val data = objectMapper.readValue(rs.getString("data"), Map::class.java) as Map<String, Any?>
        return OpsExceptionView(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            kind = kind,
            kindLabel = kind.label,
            status = rs.getString("status"),
            module = rs.getString("module"),
            referenceType = rs.getString("reference_type"),
            referenceId = rs.getString("reference_id"),
            orderId = rs.getObject("order_id", UUID::class.java)?.let(::OrderId),
            title = rs.getString("title"),
            detail = rs.getString("detail"),
            dueAt = rs.getTimestamp("due_at")?.toInstant(),
            suggestedAction = rs.getString("suggested_action"),
            suggestedLabel = rs.getString("suggested_label"),
            data = data,
            createdAt = rs.getTimestamp("created_at").toInstant(),
            resolvedAt = rs.getTimestamp("resolved_at")?.toInstant(),
            resolvedBy = rs.getString("resolved_by"),
            resolution = rs.getString("resolution"),
        )
    }
}
