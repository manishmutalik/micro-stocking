// Stand-in providers for every channel until real ones are chosen: they "deliver" into an in-memory
// outbox that tests and local runs can read, and can be told to fail. Module: notifications (module 8).
// Rules: NTF-02 (tests make WhatsApp fail to see the SMS fallback), NTF-04 (failing providers).
// TODO(decision: WhatsApp, SMS and email providers): add a MessageChannel per chosen provider (for
// example Gupshup or Interakt for WhatsApp, MSG91 for SMS) and switch the fakes off in real environments.

package com.microstock.notifications.infrastructure

import com.microstock.notifications.NotificationsProperties
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.domain.ChannelFailure
import com.microstock.notifications.domain.ChannelReceipt
import com.microstock.notifications.domain.MessageChannel
import com.microstock.notifications.domain.OutgoingMessage
import com.microstock.shared.api.ids.UuidV7
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger

/** One message a fake provider accepted. */
data class FakeDelivery(
    val channel: Channel,
    val address: String,
    val senderName: String,
    val subject: String?,
    val text: String,
    val at: Instant,
)

/**
 * What the fake providers "delivered", newest last (the latest [MAX_KEPT] only), and the switches that
 * make them fail.
 */
@Component
class FakeChannelOutbox(
    properties: NotificationsProperties,
) {
    private val deliveries = ConcurrentLinkedDeque<FakeDelivery>()
    private val failNext = ConcurrentHashMap<Channel, AtomicInteger>()
    private val alwaysFail = properties.fake.failingChannels.toMutableSet()

    /** Everything delivered so far (oldest first). */
    fun deliveries(): List<FakeDelivery> = deliveries.toList()

    /** Forgets every delivery and failure switch (tests). */
    fun reset() {
        deliveries.clear()
        failNext.clear()
    }

    /** Makes the next [count] sends on [channel] fail. */
    fun failNext(
        channel: Channel,
        count: Int,
    ) {
        failNext.getOrPut(channel) { AtomicInteger() }.set(count)
    }

    /** Makes every send on [channel] fail until [down] is false. */
    fun setDown(
        channel: Channel,
        down: Boolean,
    ) {
        if (down) alwaysFail += channel else alwaysFail -= channel
    }

    /** Records [message] on [channel], or throws when that channel is set to fail. */
    internal fun deliver(
        channel: Channel,
        message: OutgoingMessage,
    ) {
        val pending = failNext[channel]
        if (channel in alwaysFail || (pending != null && pending.getAndUpdate { maxOf(0, it - 1) } > 0)) {
            throw ChannelFailure("Test ${channel.name.lowercase()} provider is set to fail")
        }
        deliveries += FakeDelivery(channel, message.address, message.senderName, message.subject, message.text, Instant.now())
        while (deliveries.size > MAX_KEPT) deliveries.pollFirst()
    }

    private companion object {
        const val MAX_KEPT = 500
    }
}

/** A fake provider for one channel. Logs each message with the address masked. */
class FakeMessageChannel(
    override val channel: Channel,
    private val outbox: FakeChannelOutbox,
) : MessageChannel {
    private val log = LoggerFactory.getLogger(javaClass)

    override val provider = "fake-${channel.name.lowercase()}"

    override fun send(message: OutgoingMessage): ChannelReceipt {
        outbox.deliver(channel, message)
        log.info("[{}] to {} from {}: {}", provider, mask(message.address), message.senderName, message.text.lineSequence().first())
        return ChannelReceipt(provider, "fake-${UuidV7.next()}")
    }

    private fun mask(address: String): String =
        if (address.contains('@')) address.replaceBefore('@', "***") else "***" + address.takeLast(VISIBLE_DIGITS)

    private companion object {
        const val VISIBLE_DIGITS = 4
    }
}

/** Registers the fake WhatsApp, SMS and email providers: the only providers until real ones are chosen. */
@Configuration
class FakeChannelsConfiguration {
    /** Fake WhatsApp. */
    @Bean
    fun fakeWhatsAppChannel(outbox: FakeChannelOutbox): MessageChannel = FakeMessageChannel(Channel.WHATSAPP, outbox)

    /** Fake SMS. */
    @Bean
    fun fakeSmsChannel(outbox: FakeChannelOutbox): MessageChannel = FakeMessageChannel(Channel.SMS, outbox)

    /** Fake email. */
    @Bean
    fun fakeEmailChannel(outbox: FakeChannelOutbox): MessageChannel = FakeMessageChannel(Channel.EMAIL, outbox)
}
