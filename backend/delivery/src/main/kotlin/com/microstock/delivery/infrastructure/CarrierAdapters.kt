// Carrier adapters available in step 5: the test carrier `fake` (an API carrier for local work, the demo
// and contract tests) and manual adapters for Porter, Borzo and Shadowfax, which record bookings made by
// hand in the carrier apps until API access is granted. Module: delivery (module 6).
// Rules: DLV-01 (idempotent booking), DLV-03 (signed webhooks), DLV-05 (manual booking recorded).

package com.microstock.delivery.infrastructure

import com.microstock.delivery.domain.CancelResult
import com.microstock.delivery.domain.CarrierAdapter
import com.microstock.delivery.domain.CarrierBookingException
import com.microstock.delivery.domain.CarrierBookingResult
import com.microstock.delivery.domain.CarrierQuote
import com.microstock.delivery.domain.DeliveryStatus
import com.microstock.delivery.domain.DeliveryUpdate
import com.microstock.delivery.domain.FailureCause
import com.microstock.delivery.domain.TripRequest
import com.microstock.delivery.domain.WebhookRejectedException
import com.microstock.shared.api.geo.GeoDistance
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Settings of the test carrier. These are technical knobs of a fake, not Business settings: real
 * carriers quote their own prices.
 *
 * @property webhookSecret HMAC key the fake signs webhooks with (header `X-Fake-Signature`)
 * @property refuseBookings makes every booking fail, to exercise DLV-01's fallback
 */
@ConfigurationProperties("microstock.delivery.fake")
data class FakeCarrierProperties(
    val webhookSecret: String = "",
    val refuseBookings: Boolean = false,
    val basePaise: Long = 6_000,
    val perKmPaise: Long = 1_200,
    val perExtraDropPaise: Long = 2_000,
)

/**
 * The test carrier: quotes by distance, books instantly (idempotent per key), and sends signed webhooks.
 * Enabled per city in the `carriers` table like any other carrier.
 */
@Component
class FakeCarrierAdapter(
    private val properties: FakeCarrierProperties,
    private val objectMapper: ObjectMapper,
) : CarrierAdapter {
    private val bookings = ConcurrentHashMap<String, CarrierBookingResult>()

    override val code = CODE
    override val supportsMultiDrop = true

    override fun quote(request: TripRequest): CarrierQuote {
        var km = 0.0
        var from = request.pickup
        request.drops.forEach { to ->
            km += GeoDistance.meters(from.latitude, from.longitude, to.latitude, to.longitude) / METERS_PER_KM
            from = to
        }
        val price =
            properties.basePaise + (km * properties.perKmPaise).toLong() +
                (request.drops.size - 1).coerceAtLeast(0) * properties.perExtraDropPaise
        return CarrierQuote(serviceable = request.drops.isNotEmpty(), pricePaise = price)
    }

    override fun book(request: TripRequest): CarrierBookingResult {
        if (properties.refuseBookings) throw CarrierBookingException("Test carrier is refusing bookings")
        return bookings.computeIfAbsent(request.idempotencyKey) {
            CarrierBookingResult(
                "FAKE-" +
                    UUID
                        .nameUUIDFromBytes(it.toByteArray())
                        .toString()
                        .take(EXTERNAL_ID_LENGTH)
                        .uppercase(),
                quote(request).pricePaise,
            )
        }
    }

    override fun cancel(externalBookingId: String) = CancelResult(cancelled = true, chargePaise = 0)

    override fun parseWebhook(
        payload: String,
        headers: Map<String, String>,
    ): DeliveryUpdate {
        if (!signedByUs(payload, headers)) throw WebhookRejectedException("Bad or missing signature")
        val json = runCatching { objectMapper.readTree(payload) }.getOrElse { throw WebhookRejectedException("Unreadable payload") }

        fun text(field: String) = json[field]?.takeIf { !it.isNull }?.asString()

        fun required(field: String) = text(field) ?: throw WebhookRejectedException("$field missing")
        return DeliveryUpdate(
            externalEventId = required("eventId"),
            externalBookingId = required("bookingId"),
            status = DeliveryStatus.entries.firstOrNull { it.name == text("status") } ?: throw WebhookRejectedException("Unknown status"),
            dropSequence = json["dropSequence"]?.takeIf { it.isNumber }?.asInt(),
            photoUrl = text("photoUrl"),
            otpVerified = json["otpVerified"]?.asBoolean() ?: false,
            failureCause = text("failureCause")?.let { c -> FailureCause.entries.firstOrNull { it.name == c } ?: FailureCause.UNKNOWN },
            chargePaise = json["chargePaise"]?.takeIf { it.isNumber }?.asLong(),
            note = text("note"),
            occurredAt = text("occurredAt")?.let(Instant::parse) ?: Instant.now(),
        )
    }

    private fun signedByUs(
        payload: String,
        headers: Map<String, String>,
    ): Boolean {
        val signature = headers.entries.firstOrNull { it.key.equals(SIGNATURE_HEADER, ignoreCase = true) }?.value ?: return false
        return properties.webhookSecret.isNotBlank() &&
            MessageDigest.isEqual(sign(payload).toByteArray(), signature.trim().lowercase().toByteArray())
    }

    /** Hex HMAC-SHA256 of [payload] with the webhook secret, as the fake carrier sends it. */
    fun sign(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(properties.webhookSecret.toByteArray(), "HmacSHA256"))
        return mac.doFinal(payload.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Code of the test carrier. */
        const val CODE = "fake"

        /** Header holding the webhook signature. */
        const val SIGNATURE_HEADER = "X-Fake-Signature"
        private const val METERS_PER_KM = 1000.0
        private const val EXTERNAL_ID_LENGTH = 8
    }
}

/**
 * DLV-05: a carrier booked by hand in its own app. The adapter gives no quote and records the booking ID
 * and price ops type in, so the data is complete; it has no webhooks (ops update the trip by hand). It
 * is replaced by an API adapter per carrier once access is granted.
 */
open class ManualCarrierAdapter(
    override val code: String,
    override val supportsMultiDrop: Boolean,
) : CarrierAdapter {
    override fun quote(request: TripRequest) = CarrierQuote(serviceable = true, pricePaise = null)

    override fun book(request: TripRequest): CarrierBookingResult {
        val reference =
            request.manualReference?.trim()?.ifBlank { null }
                ?: throw CarrierBookingException("Book $code in its app first, then enter its booking ID")
        return CarrierBookingResult(reference, request.manualPricePaise)
    }

    override fun cancel(externalBookingId: String) = CancelResult(cancelled = true, chargePaise = null)

    override fun parseWebhook(
        payload: String,
        headers: Map<String, String>,
    ): DeliveryUpdate = throw WebhookRejectedException("$code is booked by hand and sends no webhooks yet")
}

/** Porter, booked by hand until API access (DLV-05). TODO(decision: which carriers grant API access, and when). */
@Component
class PorterManualAdapter : ManualCarrierAdapter("porter", supportsMultiDrop = true)

/** Borzo, booked by hand until API access (DLV-05). */
@Component
class BorzoManualAdapter : ManualCarrierAdapter("borzo", supportsMultiDrop = true)

/** Shadowfax, booked by hand until API access (DLV-05). */
@Component
class ShadowfaxManualAdapter : ManualCarrierAdapter("shadowfax", supportsMultiDrop = false)
