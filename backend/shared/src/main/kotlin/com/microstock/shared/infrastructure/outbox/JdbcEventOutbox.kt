// Writes domain events to the `outbox_events` table in the caller's transaction.
// Module: shared (module 0). See docs/decisions/0002-transactional-outbox.md.

package com.microstock.shared.infrastructure.outbox

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.EventId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Instant

/** [EventOutbox] backed by Postgres. */
@Component
class JdbcEventOutbox(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) : EventOutbox {
    // MANDATORY: the event must be stored in the same transaction as the change that caused it,
    // otherwise a crash could publish an event for a change that never happened (or lose one).
    @Transactional(propagation = Propagation.MANDATORY)
    override fun append(
        module: String,
        event: DomainEvent,
    ): EventId {
        val id = EventId.new()
        jdbc
            .sql(
                """
                INSERT INTO outbox_events (id, city_id, module, event_type, aggregate_type, aggregate_id, payload, occurred_at)
                VALUES (:id, :cityId, :module, :eventType, :aggregateType, :aggregateId, CAST(:payload AS jsonb), :occurredAt)
                """.trimIndent(),
            ).param("id", id.value)
            .param("cityId", event.cityId?.value)
            .param("module", module)
            .param("eventType", event.eventType)
            .param("aggregateType", event.aggregateType)
            .param("aggregateId", event.aggregateId)
            .param("payload", objectMapper.writeValueAsString(event))
            .param("occurredAt", java.sql.Timestamp.from(Instant.now(clock)))
            .update()
        return id
    }
}
