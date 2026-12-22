// What makes billing happen by itself: delivered orders and plan changes from events, and the weekly
// statement job. Module: payments (module 7). Rules: PAY-02, PAY-04, CAT-05.

package com.microstock.payments.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.payments.api.OrderBillingSource
import com.microstock.shared.api.events.EventHandler
import com.microstock.shared.api.events.PublishedEvent
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate

/** Closes finished statement weeks, one brand at a time. */
@Component
class StatementJob(
    private val statements: StatementService,
    private val catalogue: CatalogueApi,
    private val cities: CityDirectory,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * PAY-04: closes every finished week of every brand: soon after the backend starts and hourly after that,
     * so each city's Monday is caught early. One brand's failure never holds up the others.
     *
     * @return how many brand weeks were closed
     */
    @Scheduled(
        initialDelayString = "\${microstock.payments.statement-initial-delay:2m}",
        fixedDelayString = "\${microstock.payments.statement-interval:1h}",
    )
    fun run(): Int {
        val closed = cities.cities().flatMap { catalogue.billableBrands(it.id) }.sumOf { closeWeeks(it.id) }
        if (closed > 0) log.info("Billing: closed {} brand week(s)", closed)
        return closed
    }

    @Suppress("TooGenericExceptionCaught") // logged, and tried again by the next run
    private fun closeWeeks(brandId: BrandId): Int {
        var closed = 0
        try {
            while (statements.closeNextWeek(brandId)) closed++
        } catch (e: RuntimeException) {
            log.error("Billing: closing a week of brand {} failed", brandId, e)
        }
        return closed
    }
}

/** Books orders and plan changes as other modules report them. */
@Component
class BillingEventsHandler(
    private val books: MoneyBooks,
    private val statements: StatementService,
    private val orders: OrderBillingSource,
    private val objectMapper: ObjectMapper,
) : EventHandler {
    override val consumerName = "payments.billing"
    override val eventTypes = setOf("OrderStatusChanged", "OrderCancelled", "BrandPlanChanged")

    override fun handle(event: PublishedEvent) {
        val json = objectMapper.readTree(event.payloadJson)

        fun text(field: String) = json[field].asString()
        when (event.eventType) {
            "OrderStatusChanged" ->
                if (text("to") ==
                    "DELIVERED"
                ) {
                    orders.deliveredOrder(OrderId.parse(text("orderId")))?.let(books::delivered)
                }
            "OrderCancelled" -> books.cancelled(OrderId.parse(text("orderId")))
            "BrandPlanChanged" ->
                statements.planChanged(
                    BrandId.parse(text("brandId")),
                    text("fromPlan"),
                    text("toPlan"),
                    LocalDate.parse(text("effectiveFrom")),
                )
        }
    }
}
