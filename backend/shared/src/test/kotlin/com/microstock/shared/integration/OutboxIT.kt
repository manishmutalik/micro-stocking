// Integration tests for the transactional outbox and in-process relay. Module: shared.

package com.microstock.shared.integration

import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.infrastructure.outbox.OutboxRelay
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.CopyOnWriteArrayList

data class TestThingHappened(
    val thing: String,
    override val cityId: CityId? = null,
) : DomainEvent {
    override val eventType = "TestThingHappened"
    override val aggregateType = "Thing"
    override val aggregateId = thing
}

/** Records events; fails the first time it sees a "flaky" thing. */
class RecordingHandler : EventHandler {
    val seen = CopyOnWriteArrayList<String>()
    private var failedOnce = false
    override val consumerName = "test.recorder"
    override val eventTypes = setOf("TestThingHappened")

    override fun handle(event: PublishedEvent) {
        if (event.aggregateId == "flaky" && !failedOnce) {
            failedOnce = true
            error("temporary failure")
        }
        seen += event.aggregateId
    }
}

@Import(OutboxIT.HandlerConfig::class)
class OutboxIT : PostgresIntegrationTest() {
    @TestConfiguration
    class HandlerConfig {
        @Bean
        fun recordingHandler() = RecordingHandler()
    }

    @Autowired lateinit var outbox: EventOutbox

    @Autowired lateinit var relay: OutboxRelay

    @Autowired lateinit var handler: RecordingHandler

    @Autowired lateinit var tx: TransactionTemplate

    @Autowired lateinit var jdbc: JdbcClient

    @BeforeEach
    fun drain() {
        while (relay.relayBatch() > 0) Unit
        handler.seen.clear()
    }

    @Test
    fun `an event can only be written inside the transaction that makes the change`() {
        assertThatThrownBy { outbox.append("test", TestThingHappened("outside")) }
            .isInstanceOf(IllegalTransactionStateException::class.java)
    }

    @Test
    fun `an event from a rolled-back transaction is never published`() {
        runCatching {
            tx.executeWithoutResult {
                outbox.append("test", TestThingHappened("rolled-back"))
                error("business rule failed")
            }
        }
        relay.relayBatch()
        assertThat(handler.seen).doesNotContain("rolled-back")
    }

    @Test
    fun `committed events reach handlers in order`() {
        tx.executeWithoutResult {
            outbox.append("test", TestThingHappened("first"))
            outbox.append("test", TestThingHappened("second"))
        }
        relay.relayBatch()
        assertThat(handler.seen).containsExactly("first", "second")
    }

    @Test
    fun `a failed event is retried on the next run and handled exactly once`() {
        tx.executeWithoutResult { outbox.append("test", TestThingHappened("flaky")) }
        relay.relayBatch()
        assertThat(handler.seen).isEmpty()
        val error = jdbc.sql("SELECT last_error FROM outbox_events WHERE aggregate_id = 'flaky'").query(String::class.java).single()
        assertThat(error).contains("temporary failure")

        relay.relayBatch()
        relay.relayBatch()
        assertThat(handler.seen).containsExactly("flaky")
    }

    @Test
    fun `redelivering an already handled event does not run the handler again`() {
        tx.executeWithoutResult { outbox.append("test", TestThingHappened("once")) }
        relay.relayBatch()
        jdbc.sql("UPDATE outbox_events SET published_at = NULL WHERE aggregate_id = 'once'").update()
        relay.relayBatch()
        assertThat(handler.seen).containsExactly("once")
    }
}
