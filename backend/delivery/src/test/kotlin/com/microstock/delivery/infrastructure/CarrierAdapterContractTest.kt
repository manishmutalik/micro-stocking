package com.microstock.delivery.infrastructure

import com.microstock.delivery.domain.CarrierAdapter
import com.microstock.delivery.domain.CarrierBookingException
import com.microstock.delivery.domain.DeliveryStatus
import com.microstock.delivery.domain.FailureCause
import com.microstock.delivery.domain.TripRequest
import com.microstock.delivery.domain.WebhookRejectedException
import com.microstock.shared.api.geo.GeoPoint
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

/**
 * The contract every [CarrierAdapter] keeps (handover module 6): a quote never books, booking the same
 * idempotency key twice gives the same booking, cancel answers, and an unverifiable webhook is rejected.
 * A new carrier's adapter gets its own subclass of this test.
 */
abstract class CarrierAdapterContractTest {
    protected abstract val adapter: CarrierAdapter

    /** A request this adapter can book. */
    protected open fun bookable(key: String) = request(key)

    protected fun request(
        key: String,
        drops: Int = 2,
    ) = TripRequest(
        tripCode = "T-$key",
        pickup = GeoPoint(18.5622, 73.7802),
        drops = List(drops) { GeoPoint(18.5700 + it * 0.005, 73.7900) },
        readyAt = Instant.parse("2026-12-21T12:00:00Z"),
        idempotencyKey = key,
    )

    @Test
    fun `quotes a serviceable trip`() {
        assertThat(adapter.quote(request("q")).serviceable).isTrue()
    }

    @Test
    fun `DLV-01 booking twice with one idempotency key gives one booking`() {
        val first = adapter.book(bookable("same"))
        assertThat(adapter.book(bookable("same")).externalId).isEqualTo(first.externalId)
    }

    @Test
    fun `cancel answers`() {
        assertThat(adapter.cancel(adapter.book(bookable("c")).externalId).cancelled).isTrue()
    }

    @Test
    fun `DLV-03 an unsigned webhook is rejected`() {
        assertThatThrownBy { adapter.parseWebhook("""{"eventId":"e1"}""", emptyMap()) }.isInstanceOf(WebhookRejectedException::class.java)
    }
}

class FakeCarrierAdapterTest : CarrierAdapterContractTest() {
    private val properties = FakeCarrierProperties(webhookSecret = "secret")
    private val fake = FakeCarrierAdapter(properties, JsonMapper.builder().build())
    override val adapter: CarrierAdapter = fake

    @Test
    fun `prices grow with distance and extra drops`() {
        val one = fake.quote(request("a", drops = 1)).pricePaise!!
        val two = fake.quote(request("b", drops = 2)).pricePaise!!
        assertThat(one).isGreaterThanOrEqualTo(properties.basePaise)
        assertThat(two).isGreaterThan(one + properties.perExtraDropPaise - 1)
    }

    @Test
    fun `DLV-03 a signed webhook becomes a delivery update`() {
        val payload =
            """{"eventId":"e1","bookingId":"FAKE-1","status":"FAILED","failureCause":"WRONG_ADDRESS","occurredAt":"2026-12-21T13:00:00Z"}"""
        val update = fake.parseWebhook(payload, mapOf("x-fake-signature" to fake.sign(payload)))
        assertThat(update.status).isEqualTo(DeliveryStatus.FAILED)
        assertThat(update.failureCause).isEqualTo(FailureCause.WRONG_ADDRESS)
        assertThatThrownBy {
            fake.parseWebhook(
                payload,
                mapOf("X-Fake-Signature" to "00"),
            )
        }.isInstanceOf(WebhookRejectedException::class.java)
    }

    @Test
    fun `can be told to refuse bookings to test fallback`() {
        val refusing = FakeCarrierAdapter(properties.copy(refuseBookings = true), JsonMapper.builder().build())
        assertThatThrownBy { refusing.book(request("r")) }.isInstanceOf(CarrierBookingException::class.java)
    }
}

class ManualCarrierAdapterTest : CarrierAdapterContractTest() {
    override val adapter: CarrierAdapter = PorterManualAdapter()

    override fun bookable(key: String) = request(key).copy(manualReference = "PORTER-$key", manualPricePaise = 15_000)

    @Test
    fun `DLV-05 a manual carrier gives no price and needs the booking ID typed in`() {
        assertThat(adapter.quote(request("q")).pricePaise).isNull()
        assertThatThrownBy { adapter.book(request("no-ref")) }.isInstanceOf(CarrierBookingException::class.java)
        assertThat(adapter.book(bookable("x")).pricePaise).isEqualTo(15_000)
        assertThat(ShadowfaxManualAdapter().supportsMultiDrop).isFalse()
    }
}
