// Integration tests for the audit log. Module: shared. Rules: OPS-01.

package com.microstock.shared.integration

import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

class AuditLogIT : PostgresIntegrationTest() {
    @Autowired lateinit var auditLog: AuditLog

    @Autowired lateinit var jdbc: JdbcClient

    @Autowired lateinit var tx: TransactionTemplate

    private fun entry(id: String) =
        AuditEntry(
            category = AuditCategory.STOCK,
            action = "stock.written-off",
            entityType = "StockBatch",
            entityId = id,
            actor = "user:test(ops)",
            reason = "Damaged in transit",
            before = mapOf("onHand" to 10),
            after = mapOf("onHand" to 8),
        )

    @Test
    fun `records who changed what, why and the values before and after (OPS-01)`() {
        val id = tx.execute { auditLog.record(entry("batch-1")) }!!
        val row =
            jdbc
                .sql("SELECT actor, reason, before_json->>'onHand', after_json->>'onHand' FROM audit_log WHERE id = :id")
                .param("id", id.value)
                .query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)) }
                .single()
        assertThat(row).containsExactly("user:test(ops)", "Damaged in transit", "10", "8")
    }

    @Test
    fun `audit entries can never be edited or deleted`() {
        val id = tx.execute { auditLog.record(entry("batch-2")) }!!
        assertThatThrownBy { jdbc.sql("UPDATE audit_log SET reason = 'changed' WHERE id = :id").param("id", id.value).update() }
            .hasMessageContaining("append-only")
        assertThatThrownBy { jdbc.sql("DELETE FROM audit_log WHERE id = :id").param("id", id.value).update() }
            .hasMessageContaining("append-only")
    }

    @Test
    fun `an audit entry is only written together with the change it describes`() {
        assertThatThrownBy { auditLog.record(entry("batch-3")) }
            .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException::class.java)
    }
}
