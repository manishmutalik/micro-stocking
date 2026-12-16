// Domain events and the transactional outbox interface. Module: shared (module 0).
// See docs/decisions/0002-transactional-outbox.md.

package com.microstock.shared.api.events

import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.EventId
import java.time.Instant

/**
 * Something that happened in a module that other modules may react to, such as `OrderPaid`.
 * Implementations are immutable data classes; their properties become the event payload (JSON).
 */
interface DomainEvent {
    /** Event name as listed in the handover, e.g. `StockistApproved`. */
    val eventType: String

    /** Kind of record the event is about, e.g. `Order`. */
    val aggregateType: String

    /** ID of that record, as text. */
    val aggregateId: String

    /** City the event belongs to (every record carries a city), or null for network-wide events. */
    val cityId: CityId?
}

/**
 * Writes events to the outbox table **in the caller's database transaction**, so an event is
 * stored if and only if the change that caused it is committed. A relay publishes them afterwards.
 */
interface EventOutbox {
    /**
     * Appends [event] to the outbox.
     *
     * @param module the publishing module, e.g. `inventory`
     * @return the new event's ID
     * @throws org.springframework.transaction.IllegalTransactionStateException if called outside a transaction
     */
    fun append(
        module: String,
        event: DomainEvent,
    ): EventId
}

/**
 * An event as delivered to handlers by the relay.
 *
 * @property payloadJson the event's properties as JSON; handlers parse what they need
 */
data class PublishedEvent(
    val id: EventId,
    val module: String,
    val eventType: String,
    val aggregateType: String,
    val aggregateId: String,
    val cityId: CityId?,
    val payloadJson: String,
    val occurredAt: Instant,
)

/**
 * Reacts to events from other modules. Delivery is at least once; the in-process publisher
 * records each (consumer, event) pair so a handler sees an event once even if the relay retries.
 */
interface EventHandler {
    /** Unique, stable name of this consumer, e.g. `inventory.order-paid`. */
    val consumerName: String

    /** Event types this handler wants. */
    val eventTypes: Set<String>

    /** Handles one event, inside its own database transaction. Throwing makes the relay retry. */
    fun handle(event: PublishedEvent)
}
