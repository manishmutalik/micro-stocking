// Publishes unpublished outbox events in order. Module: shared (module 0).
// See docs/decisions/0002-transactional-outbox.md.

package com.microstock.shared.infrastructure.outbox

import com.microstock.shared.SharedProperties
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.EventId
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/**
 * Polls `outbox_events` and hands each unpublished event to the [EventPublisher].
 *
 * Rows are locked with `FOR UPDATE SKIP LOCKED`, so several app instances can run the relay
 * without publishing the same event twice at the same moment. A failed event stays unpublished,
 * its attempt count and error are recorded, and it is retried on the next run.
 */
@Component
class OutboxRelay(
    private val jdbc: JdbcClient,
    private val publisher: EventPublisher,
    private val properties: SharedProperties,
    transactionManager: PlatformTransactionManager,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val transaction = TransactionTemplate(transactionManager)

    /** Runs every `microstock.outbox.relay-interval`. */
    @Scheduled(fixedDelayString = "\${microstock.outbox.relay-interval:1s}")
    fun scheduledRelay() {
        relayBatch()
    }

    /**
     * Publishes up to `microstock.outbox.batch-size` events.
     *
     * @return the number of events published successfully
     */
    fun relayBatch(): Int = transaction.execute { relayLockedBatch() } ?: 0

    // Runs inside one transaction so the row locks are held until every event is marked.
    private fun relayLockedBatch(): Int {
        val batch = lockNextBatch()
        var published = 0
        for (event in batch) {
            try {
                publisher.publish(event)
                markPublished(event.id)
                published++
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Any handler failure must not stop the batch; the event is retried next run.
                log.warn("Outbox event {} ({}) failed, will retry: {}", event.id, event.eventType, e.message)
                markFailed(event.id, e.message ?: e.javaClass.name)
            }
        }
        return published
    }

    private fun lockNextBatch(): List<PublishedEvent> =
        jdbc
            .sql(
                """
                SELECT id, module, event_type, aggregate_type, aggregate_id, city_id, payload::text AS payload, occurred_at
                FROM outbox_events WHERE published_at IS NULL
                ORDER BY occurred_at, id LIMIT :limit FOR UPDATE SKIP LOCKED
                """.trimIndent(),
            ).param("limit", properties.outbox.batchSize)
            .query { rs, _ ->
                PublishedEvent(
                    id = EventId(rs.getObject("id", UUID::class.java)),
                    module = rs.getString("module"),
                    eventType = rs.getString("event_type"),
                    aggregateType = rs.getString("aggregate_type"),
                    aggregateId = rs.getString("aggregate_id"),
                    cityId = rs.getObject("city_id", UUID::class.java)?.let(::CityId),
                    payloadJson = rs.getString("payload"),
                    occurredAt = rs.getTimestamp("occurred_at").toInstant(),
                )
            }.list()

    private fun markPublished(id: EventId) {
        jdbc
            .sql("UPDATE outbox_events SET published_at = now(), attempts = attempts + 1, last_error = NULL WHERE id = :id")
            .param("id", id.value)
            .update()
    }

    private fun markFailed(
        id: EventId,
        error: String,
    ) {
        jdbc
            .sql("UPDATE outbox_events SET attempts = attempts + 1, last_error = :error WHERE id = :id")
            .param("id", id.value)
            .param("error", error.take(MAX_ERROR_LENGTH))
            .update()
    }

    private companion object {
        const val MAX_ERROR_LENGTH = 2000
    }
}
