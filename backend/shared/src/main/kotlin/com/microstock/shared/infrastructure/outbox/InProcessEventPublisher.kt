// Delivers outbox events to EventHandler beans in the same JVM, once per consumer.
// Module: shared (module 0).

package com.microstock.shared.infrastructure.outbox

import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate

/**
 * Calls each interested [EventHandler] in its own transaction. Before handling, it records
 * (consumer, event) in `processed_events`; if the row already exists the handler has already
 * seen the event and is skipped. A failing handler rolls back only its own work.
 */
@Component
class InProcessEventPublisher(
    private val handlers: List<EventHandler>,
    private val jdbc: JdbcClient,
    transactionManager: PlatformTransactionManager,
) : EventPublisher {
    private val newTransaction =
        TransactionTemplate(transactionManager).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
        }

    override fun publish(event: PublishedEvent) {
        handlers.filter { event.eventType in it.eventTypes }.forEach { handler ->
            newTransaction.executeWithoutResult {
                if (markProcessed(handler.consumerName, event)) handler.handle(event)
            }
        }
    }

    // Returns false when this consumer already processed the event (redelivery).
    private fun markProcessed(
        consumer: String,
        event: PublishedEvent,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO processed_events (consumer, event_id, city_id) VALUES (:consumer, :eventId, :cityId)
                ON CONFLICT DO NOTHING
                """.trimIndent(),
            ).param("consumer", consumer)
            .param("eventId", event.id.value)
            .param("cityId", event.cityId?.value)
            .update() == 1
}
