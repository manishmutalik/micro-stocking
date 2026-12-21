// Database access for carriers, bookings, carrier events, proof of delivery and failed deliveries.
// Module: delivery (module 6). Rules: DLV-02, DLV-03, DLV-04, DLV-05.

package com.microstock.delivery.infrastructure

import com.microstock.delivery.domain.FailureCause
import com.microstock.delivery.domain.Payer
import com.microstock.shared.api.ids.CarrierBookingId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.TripId
import com.microstock.shared.api.ids.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** A carrier enabled (or not) in a city. */
data class CarrierRow(
    val cityId: CityId,
    val code: String,
    val name: String,
    val mode: String,
    val supportsMultiDrop: Boolean,
    val enabled: Boolean,
)

/** A booking row. */
data class BookingRow(
    val id: CarrierBookingId,
    val cityId: CityId,
    val tripId: TripId,
    val carrierCode: String,
    val externalId: String?,
    val quotedPaise: Long?,
    val finalPaise: Long?,
    val status: String,
    val bookedBy: String,
    val failureReason: String?,
    val handoverPhotoKey: String?,
    val pickedUpAt: Instant?,
    val createdAt: Instant,
)

/** A failed delivery (DLV-04). */
data class FailedDeliveryRow(
    val id: UUID,
    val cityId: CityId,
    val bookingId: CarrierBookingId,
    val tripId: TripId,
    val orderId: OrderId,
    val cause: FailureCause,
    val payer: Payer,
    val costPaise: Long,
    val carrierNote: String?,
    val status: String,
    val resolution: String?,
    val createdAt: Instant,
)

/** Delivery tables. */
@Repository
class JdbcDelivery(
    private val jdbc: JdbcClient,
) {
    /** Carriers of a city (enabled ones only when [enabledOnly]). */
    fun carriers(
        cityId: CityId,
        enabledOnly: Boolean = true,
    ): List<CarrierRow> =
        jdbc
            .sql("SELECT * FROM carriers WHERE city_id = :city AND (enabled OR NOT :enabledOnly) ORDER BY name")
            .param("city", cityId.value)
            .param("enabledOnly", enabledOnly)
            .query { rs, _ ->
                CarrierRow(
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("mode"),
                    rs.getBoolean("supports_multi_drop"),
                    rs.getBoolean("enabled"),
                )
            }.list()

    /** Saves a carrier for a city (seed and ops), keeping an existing row. */
    fun upsertCarrier(row: CarrierRow) {
        jdbc
            .sql(
                """
                INSERT INTO carriers (city_id, code, name, mode, supports_multi_drop, enabled)
                VALUES (:city, :code, :name, :mode, :multi, :enabled) ON CONFLICT (city_id, code) DO NOTHING
                """.trimIndent(),
            ).param("city", row.cityId.value)
            .param("code", row.code)
            .param("name", row.name)
            .param("mode", row.mode)
            .param("multi", row.supportsMultiDrop)
            .param("enabled", row.enabled)
            .update()
    }

    /** Saves a booking. */
    fun insertBooking(
        row: BookingRow,
        idempotencyKey: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO carrier_bookings (id, city_id, trip_id, carrier_code, external_id, quoted_paise, final_paise, status,
                    idempotency_key, booked_by, failure_reason)
                VALUES (:id, :city, :trip, :carrier, :external, :quoted, :final, :status, :key, :by, :failure)
                """.trimIndent(),
            ).param("id", row.id.value)
            .param("city", row.cityId.value)
            .param("trip", row.tripId.value)
            .param("carrier", row.carrierCode)
            .param("external", row.externalId)
            .param("quoted", row.quotedPaise)
            .param("final", row.finalPaise)
            .param("status", row.status)
            .param("key", idempotencyKey)
            .param("by", row.bookedBy)
            .param("failure", row.failureReason)
            .update()
    }

    /** The live booking of a trip (not cancelled or failed to book), or null. */
    fun liveForTrip(
        tripId: TripId,
        forUpdate: Boolean = false,
    ): BookingRow? =
        jdbc
            .sql(
                "SELECT * FROM carrier_bookings WHERE trip_id = :trip AND status NOT IN ('CANCELLED', 'BOOKING_FAILED')" +
                    if (forUpdate) " FOR UPDATE" else "",
            ).param("trip", tripId.value)
            .query { rs, _ -> booking(rs) }
            .optional()
            .orElse(null)

    /** Every booking attempt of a trip, oldest first. */
    fun forTrip(tripId: TripId): List<BookingRow> =
        jdbc
            .sql("SELECT * FROM carrier_bookings WHERE trip_id = :trip ORDER BY created_at")
            .param("trip", tripId.value)
            .query { rs, _ -> booking(rs) }
            .list()

    /** A booking by the carrier's own ID, locked. */
    fun byExternalId(
        carrierCode: String,
        externalId: String,
    ): BookingRow? =
        jdbc
            .sql("SELECT * FROM carrier_bookings WHERE carrier_code = :carrier AND external_id = :external FOR UPDATE")
            .param("carrier", carrierCode)
            .param("external", externalId)
            .query { rs, _ -> booking(rs) }
            .optional()
            .orElse(null)

    /** Moves a booking to [status]. */
    fun updateStatus(
        id: CarrierBookingId,
        status: String,
    ) {
        jdbc
            .sql(
                "UPDATE carrier_bookings SET status = :status, updated_at = now() WHERE id = :id",
            ).param("id", id.value)
            .param("status", status)
            .update()
    }

    /** Records the stockist's handover photo and the pickup time. */
    fun markPickedUp(
        id: CarrierBookingId,
        photoKey: String?,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                UPDATE carrier_bookings SET status = 'PICKED_UP', handover_photo_key = coalesce(:photo, handover_photo_key),
                    picked_up_at = coalesce(picked_up_at, :at), updated_at = now() WHERE id = :id
                """.trimIndent(),
            ).param("id", id.value)
            .param("photo", photoKey)
            .param("at", Timestamp.from(at))
            .update()
    }

    /**
     * DLV-03: stores a raw webhook. Returns false when the carrier already sent this event ID (the
     * duplicate is ignored).
     */
    @Suppress("LongParameterList")
    fun insertEvent(
        cityId: CityId,
        carrierCode: String,
        externalEventId: String,
        bookingId: CarrierBookingId?,
        payload: String,
        headersJson: String,
        outcome: String,
    ): Boolean =
        jdbc
            .sql(
                """
                INSERT INTO carrier_events (id, city_id, carrier_code, external_event_id, booking_id, payload, headers, outcome)
                VALUES (:id, :city, :carrier, :event, :booking, :payload, CAST(:headers AS jsonb), :outcome)
                ON CONFLICT (carrier_code, external_event_id) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("city", cityId.value)
            .param("carrier", carrierCode)
            .param("event", externalEventId)
            .param("booking", bookingId?.value)
            .param("payload", payload)
            .param("headers", headersJson)
            .param("outcome", outcome)
            .update() == 1

    /** Updates the outcome of a stored event. */
    fun setEventOutcome(
        carrierCode: String,
        externalEventId: String,
        outcome: String,
    ) {
        jdbc
            .sql("UPDATE carrier_events SET outcome = :outcome WHERE carrier_code = :carrier AND external_event_id = :event")
            .param("carrier", carrierCode)
            .param("event", externalEventId)
            .param("outcome", outcome)
            .update()
    }

    /** How many events a carrier has sent with this ID (0 or 1, DLV-03). */
    fun eventCount(
        carrierCode: String,
        externalEventId: String,
    ): Int =
        jdbc
            .sql("SELECT count(*) FROM carrier_events WHERE carrier_code = :carrier AND external_event_id = :event")
            .param("carrier", carrierCode)
            .param("event", externalEventId)
            .query(Int::class.java)
            .single()

    /** DLV-02: records proof of delivery for one order (once per booking and order). */
    fun insertProof(
        booking: BookingRow,
        orderId: OrderId,
        photoUrl: String,
        otpVerified: Boolean,
        at: Instant,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO proof_of_delivery (id, city_id, booking_id, order_id, photo_url, otp_verified, delivered_at)
                VALUES (:id, :city, :booking, :order, :photo, :otp, :at) ON CONFLICT (booking_id, order_id) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("city", booking.cityId.value)
            .param("booking", booking.id.value)
            .param("order", orderId.value)
            .param("photo", photoUrl)
            .param("otp", otpVerified)
            .param("at", Timestamp.from(at))
            .update()
    }

    /** DLV-04: records a failed delivery for one order; returns its ID (existing one when repeated). */
    @Suppress("LongParameterList")
    fun insertFailure(
        booking: BookingRow,
        orderId: OrderId,
        cause: FailureCause,
        costPaise: Long,
        note: String?,
    ): UUID {
        jdbc
            .sql(
                """
                INSERT INTO failed_deliveries (id, city_id, booking_id, trip_id, order_id, cause, payer, cost_paise, carrier_note, status)
                VALUES (:id, :city, :booking, :trip, :order, :cause, :payer, :cost, :note, 'OPEN')
                ON CONFLICT (booking_id, order_id) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.next())
            .param("city", booking.cityId.value)
            .param("booking", booking.id.value)
            .param("trip", booking.tripId.value)
            .param("order", orderId.value)
            .param("cause", cause.name)
            .param("payer", cause.payer.name)
            .param("cost", costPaise)
            .param("note", note)
            .update()
        return jdbc
            .sql("SELECT id FROM failed_deliveries WHERE booking_id = :booking AND order_id = :order")
            .param("booking", booking.id.value)
            .param("order", orderId.value)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .single()
    }

    /** One failed delivery, or null. */
    fun failure(
        id: UUID,
        forUpdate: Boolean = false,
    ): FailedDeliveryRow? =
        jdbc
            .sql("SELECT * FROM failed_deliveries WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id)
            .query { rs, _ -> failureRow(rs) }
            .optional()
            .orElse(null)

    /** DLV-04: sets the confirmed cause (and so the payer) and closes the failure. */
    fun resolveFailure(
        id: UUID,
        cause: FailureCause,
        resolution: String,
        actor: String,
    ) {
        jdbc
            .sql(
                """
                UPDATE failed_deliveries SET cause = :cause, payer = :payer, status = 'RESOLVED', resolution = :resolution,
                    resolved_by = :actor, resolved_at = now() WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("cause", cause.name)
            .param("payer", cause.payer.name)
            .param("resolution", resolution)
            .param("actor", actor)
            .update()
    }

    private fun booking(rs: ResultSet) =
        BookingRow(
            id = CarrierBookingId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            tripId = TripId(rs.getObject("trip_id", UUID::class.java)),
            carrierCode = rs.getString("carrier_code"),
            externalId = rs.getString("external_id"),
            quotedPaise = rs.getObject("quoted_paise") as Long?,
            finalPaise = rs.getObject("final_paise") as Long?,
            status = rs.getString("status"),
            bookedBy = rs.getString("booked_by"),
            failureReason = rs.getString("failure_reason"),
            handoverPhotoKey = rs.getString("handover_photo_key"),
            pickedUpAt = rs.getTimestamp("picked_up_at")?.toInstant(),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )

    private fun failureRow(rs: ResultSet) =
        FailedDeliveryRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            bookingId = CarrierBookingId(rs.getObject("booking_id", UUID::class.java)),
            tripId = TripId(rs.getObject("trip_id", UUID::class.java)),
            orderId = OrderId(rs.getObject("order_id", UUID::class.java)),
            cause = FailureCause.valueOf(rs.getString("cause")),
            payer = Payer.valueOf(rs.getString("payer")),
            costPaise = rs.getLong("cost_paise"),
            carrierNote = rs.getString("carrier_note"),
            status = rs.getString("status"),
            resolution = rs.getString("resolution"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )
}
