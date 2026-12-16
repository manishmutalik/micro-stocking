// Where the outbox relay sends events. In-process today; a Kafka publisher can replace it later
// without touching any module. Module: shared (module 0).

package com.microstock.shared.infrastructure.outbox

import com.microstock.shared.api.events.PublishedEvent

/** Delivers one stored event to its consumers. Throwing means "try again later". */
fun interface EventPublisher {
    /** Publishes [event]; must be safe to call more than once for the same event. */
    fun publish(event: PublishedEvent)
}
