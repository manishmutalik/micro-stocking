// Writes audit entries to the append-only `audit_log` table. Module: shared (module 0). Rules: OPS-01, IDN-04.

package com.microstock.shared.infrastructure.audit

import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.ids.AuditEntryId
import com.microstock.shared.web.RequestIds
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper

/** [AuditLog] backed by Postgres. The table rejects UPDATE and DELETE with a trigger. */
@Component
class JdbcAuditLog(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) : AuditLog {
    // MANDATORY: an audit entry must commit or roll back together with the change it describes.
    @Transactional(propagation = Propagation.MANDATORY)
    override fun record(entry: AuditEntry): AuditEntryId {
        val id = AuditEntryId.new()
        jdbc
            .sql(
                """
                INSERT INTO audit_log (id, city_id, category, action, entity_type, entity_id, actor, reason,
                                       before_json, after_json, request_id)
                VALUES (:id, :cityId, :category, :action, :entityType, :entityId, :actor, :reason,
                        CAST(:before AS jsonb), CAST(:after AS jsonb), :requestId)
                """.trimIndent(),
            ).param("id", id.value)
            .param("cityId", entry.cityId?.value)
            .param("category", entry.category.name)
            .param("action", entry.action)
            .param("entityType", entry.entityType)
            .param("entityId", entry.entityId)
            .param("actor", entry.actor)
            .param("reason", entry.reason)
            .param("before", entry.before?.let(objectMapper::writeValueAsString))
            .param("after", entry.after?.let(objectMapper::writeValueAsString))
            .param("requestId", entry.requestId ?: RequestIds.current())
            .update()
        return id
    }
}
