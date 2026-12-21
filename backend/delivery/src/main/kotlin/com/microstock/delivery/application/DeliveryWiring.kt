// Delivery's answers to dispatch (carrier quotes) and its reactions to other modules' events
// (handover module 6 consumes TripPlanned and OrderCancelled). Module: delivery (module 6).
// Rules: DLV-01, DSP-04 (multi-drop support per carrier), DLV-05.

package com.microstock.delivery.application

import com.microstock.delivery.domain.CarrierAdapter
import com.microstock.delivery.domain.TripRequest
import com.microstock.delivery.infrastructure.JdbcDelivery
import com.microstock.dispatch.api.CarrierOptionView
import com.microstock.dispatch.api.CarrierQuotes
import com.microstock.dispatch.api.DispatchApi
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.TripId
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Instant

/** DLV-01: the enabled carriers of a city that can serve a trip, with their quotes (null for manual ones). */
@Component
class CarrierQuotesProvider(
    private val store: JdbcDelivery,
    private val adapters: List<CarrierAdapter>,
) : CarrierQuotes {
    override fun options(
        cityId: CityId,
        pickup: GeoPoint,
        drops: List<GeoPoint>,
    ): List<CarrierOptionView> =
        store.carriers(cityId).mapNotNull { carrier ->
            val quote = adapterFor(carrier.code)?.quote(TripRequest("quote", pickup, drops, Instant.EPOCH, "quote"))
            if (quote == null ||
                !quote.serviceable
            ) {
                null
            } else {
                CarrierOptionView(carrier.code, carrier.name, carrier.supportsMultiDrop, quote.pricePaise)
            }
        }

    private fun adapterFor(code: String): CarrierAdapter? = adapters.firstOrNull { it.code == code }
}

/** Books planned trips (DLV-01) and cancels bookings whose only order was cancelled. */
@Component
class DeliveryEventsHandler(
    private val bookings: BookingService,
    private val dispatch: DispatchApi,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "delivery.trips-and-orders"
    override val eventTypes = setOf("TripPlanned", "OrderCancelled")

    override fun handle(event: PublishedEvent) {
        val json = objectMapper.readTree(event.payloadJson)
        when (event.eventType) {
            "TripPlanned" -> json["tripId"]?.asString()?.let(TripId::parse)?.let(bookings::autoBook)
            "OrderCancelled" -> {
                val orderId = json["orderId"]?.asString()?.let(OrderId::parse) ?: return
                dispatch.tripsForOrder(orderId).forEach { tripId ->
                    val others =
                        dispatch
                            .trip(tripId)
                            ?.drops
                            .orEmpty()
                            .flatMap { it.orderIds }
                            .filter { it != orderId }
                    if (others.isEmpty()) bookings.cancelIfNotPickedUp(tripId, "Order cancelled")
                }
            }
        }
    }
}
