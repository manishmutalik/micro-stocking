// Step 6 milestone: each event produces its messages (handover module 8 acceptance, with fake channels).
// Rules: NTF-01, NTF-02, NTF-03, NTF-04, IDN-01 (sign-in code by SMS), OPS-01, OPS-02.

package com.microstock.app.notifications

import com.microstock.app.dispatch.DispatchTestSupport
import com.microstock.catalogue.api.CatalogueApi
import com.microstock.dispatch.api.AssignmentFailed
import com.microstock.dispatch.api.DISPATCH_MODULE
import com.microstock.dispatch.api.PackDeadlineMissed
import com.microstock.inventory.api.BatchNearExpiry
import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.api.LowStock
import com.microstock.notifications.application.NotificationSender
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.infrastructure.FakeChannelOutbox
import com.microstock.notifications.infrastructure.FakeDelivery
import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.put
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class MilestoneStep6IT : DispatchTestSupport() {
    @Autowired lateinit var sender: NotificationSender

    @Autowired lateinit var fake: FakeChannelOutbox

    @Autowired lateinit var outbox: EventOutbox

    @Autowired lateinit var catalogue: CatalogueApi

    @Autowired lateinit var jdbc: JdbcClient

    @Autowired lateinit var tx: TransactionTemplate

    private val monsoonMillAdmin = "+919810000002"
    private val opsEmail = "ops@microstock.example"

    @BeforeEach
    fun clean() {
        relayEvents()
        sendAll()
        fake.reset()
    }

    @Test
    fun `NTF-01 an order's life produces the customer, brand and stockist messages, in the brand's name`() {
        val order = placePaidOrder()
        sendAll()
        val customerPhone = customerPhoneOf(order.orderId)

        // OrderPaid: the customer's confirmation comes from the brand, the network only in small print.
        val confirmation = deliveredTo(customerPhone).single()
        assertThat(confirmation.channel).isEqualTo(Channel.WHATSAPP)
        assertThat(confirmation.senderName).isEqualTo("Monsoon Mill")
        assertThat(confirmation.text).startsWith("Monsoon Mill: thank you for your order #")
        assertThat(confirmation.text).contains("/t/${order.trackingToken}")
        assertThat(
            confirmation.text
                .lines()
                .dropLast(1)
                .joinToString(),
        ).doesNotContain("Micro Stockist")
        assertThat(confirmation.text.lines().last()).isEqualTo("Delivered by Micro Stockist")
        // OrderPaid: the brand's team hears about the new order.
        assertThat(deliveredTo(monsoonMillAdmin).map { it.text }).anyMatch { it.startsWith("New order #") }
        // StockistAssigned: the stockist gets the pick request with the pack deadline.
        val stockistId = liveAssignment(order.orderId)["stockistId"].asString()
        val pickRequest = deliveredTo(stockistPhone(stockistId)).single()
        assertThat(pickRequest.text).startsWith("New pick request: order #").contains("Pack by")
    }

    @Test
    fun `NTF-02 pickup and a failed delivery tell the customer, brand and ops, and every send is logged`() {
        val order = placePaidOrder()
        val stockistId = liveAssignment(order.orderId)["stockistId"].asString()
        val customerPhone = customerPhoneOf(order.orderId)

        // DeliveryStatusChanged (picked up / out for delivery): one tracking message, not one per status.
        val packed = pack(order.orderId)
        relayEvents()
        val tripId = planAndBook(packed["slotId"].asString(), order.orderId)
        val stockist = stockistBearer(stockistId)
        postJson("/api/v1/trips/$tripId/handover", """{"photoKey":"${photo(stockist)}"}""", stockist)
        relayEvents()
        simulate(tripId, """"status":"OUT_FOR_DELIVERY"""")
        assertThat(deliveredTo(customerPhone).filter { it.text.contains("is on its way") }).hasSize(1)

        // DeliveryFailed: the customer gets a link, the brand a notice, ops an email.
        simulate(tripId, """"status":"FAILED","failureCause":"CUSTOMER_UNAVAILABLE"""")
        assertThat(deliveredTo(customerPhone).map { it.text }).anyMatch { it.startsWith("Monsoon Mill: we couldn't deliver") }
        assertThat(deliveredTo(monsoonMillAdmin).map { it.text })
            .anyMatch { it.startsWith("Delivery failed for order") && it.contains("customer unavailable") }
        assertThat(deliveredTo(opsEmail).single { it.subject.orEmpty().startsWith("Delivery failed") }.channel).isEqualTo(Channel.EMAIL)

        // NTF-02: every send is logged with its outcome, and ops can read the order's messages (addresses masked).
        val log = getJson("/api/v1/notifications/orders/${order.orderId}", staffBearer()).toList()
        assertThat(log.map { it["templateKey"].asString() }).contains(
            "order_paid.customer",
            "stockist_assigned.stockist",
            "out_for_delivery.customer",
            "delivery_failed.customer",
            "delivery_failed.brand",
            "delivery_failed.ops",
        )
        assertThat(log.map { it["status"].asString() }).containsOnly("SENT")
        assertThat(log.first()["address"].asString()).startsWith("••••").doesNotContain(customerPhone.drop(3))
    }

    @Test
    fun `NTF-03 stock alerts reach the brand, the stockist in their language, and ops`() {
        val sku = catalogue.skusOfBrand(PunePilotSeed.BRAND_MONSOON_MILL).first()
        val stockist = PunePilotSeed.STOCKIST_2
        setStockistLanguage(stockist, "hi")
        try {
            publish(
                INVENTORY_MODULE,
                LowStock(sku.id, PunePilotSeed.BRAND_MONSOON_MILL, PunePilotSeed.AREA_BANER, 4, 10, PunePilotSeed.CITY_PUNE),
                BatchNearExpiry(
                    StockBatchId(UUID.randomUUID()),
                    sku.id,
                    PunePilotSeed.BRAND_MONSOON_MILL,
                    stockist,
                    "MM-0042",
                    LocalDate.now().plusDays(30),
                    6,
                    PunePilotSeed.CITY_PUNE,
                ),
            )
            sendAll()

            // LowStock: restock alert for the brand, rebalance hint for ops.
            assertThat(deliveredTo(monsoonMillAdmin).map { it.text })
                .anyMatch { it.startsWith("Restock alert: ${sku.name} is down to 4 units in Baner") }
            assertThat(deliveredTo(opsEmail).map { it.subject }).anyMatch { it == "Rebalance hint: ${sku.name} in Baner" }
            // BatchNearExpiry: pull-back for the brand, set-aside for the stockist (in Hindi), alert for ops.
            assertThat(
                deliveredTo(monsoonMillAdmin).map { it.text },
            ).anyMatch { it.startsWith("Pull-back needed: ${sku.name} batch MM-0042") }
            assertThat(deliveredTo(stockistPhone(stockist.toString())).single().text).startsWith("कृपया ${sku.name} बैच MM-0042")
            assertThat(deliveredTo(opsEmail).map { it.subject }).anyMatch { it == "Near expiry: ${sku.name} batch MM-0042" }
        } finally {
            setStockistLanguage(stockist, "en")
        }
    }

    @Test
    fun `AssignmentFailed and a missed pack deadline tell the customer, the stockist and ops`() {
        val order = placePaidOrder()
        val stockistId = StockistId.parse(liveAssignment(order.orderId)["stockistId"].asString())
        sendAll()
        fake.reset()
        val orderId = OrderId.parse(order.orderId)
        publish(
            DISPATCH_MODULE,
            PackDeadlineMissed(orderId, PunePilotSeed.BRAND_MONSOON_MILL, stockistId, Instant.now(), false, PunePilotSeed.CITY_PUNE),
            AssignmentFailed(orderId, PunePilotSeed.BRAND_MONSOON_MILL, "Pack deadline missed; no other stockist", PunePilotSeed.CITY_PUNE),
            AssignmentFailed(orderId, PunePilotSeed.BRAND_MONSOON_MILL, "Second part failed too", PunePilotSeed.CITY_PUNE),
        )
        sendAll()
        assertThat(deliveredTo(stockistPhone(stockistId.toString())).single().text).startsWith("Reminder: order #")
        // "Delay notice if needed": once per order, however many parts fail.
        assertThat(
            deliveredTo(customerPhoneOf(order.orderId)).single().text,
        ).startsWith("Monsoon Mill: your order #").contains("a little late")
        assertThat(deliveredTo(opsEmail).filter { it.subject.orEmpty().startsWith("Order needs a stockist") }).hasSize(2)
    }

    @Test
    fun `statements and payouts (published from build step 8) reach the brand and the stockist`() {
        publish(
            "payments",
            TestEvent(
                "StatementIssued",
                "Brand",
                mapOf(
                    "brandId" to PunePilotSeed.BRAND_SAFFRON_HEARTH.toString(),
                    "period" to "Dec 2026",
                    "totalPaise" to 1_250_000,
                ),
            ),
            TestEvent(
                "PayoutSent",
                "Stockist",
                mapOf(
                    "stockistId" to PunePilotSeed.STOCKIST_1.toString(),
                    "period" to "Dec 2026",
                    "amountPaise" to 420_000,
                ),
            ),
        )
        sendAll()
        assertThat(deliveredTo("+919810000001").single().text).isEqualTo(
            "Your statement for Dec 2026 is ready: ₹12,500. See it in the brand portal: http://localhost:3001",
        )
        assertThat(deliveredTo(stockistPhone(PunePilotSeed.STOCKIST_1.toString())).single().text).contains("₹4,200")
    }

    @Test
    fun `NTF-02 when WhatsApp fails the message goes by SMS, and both tries are logged`() {
        fake.failNext(Channel.WHATSAPP, 1)
        val order = placePaidOrder()
        sendAll()
        val customerPhone = customerPhoneOf(order.orderId)
        val sms = deliveredTo(customerPhone).single()
        assertThat(sms.channel).isEqualTo(Channel.SMS)
        assertThat(sms.text).startsWith("Monsoon Mill: thank you")
        val rows = customerRows(order.orderId, "order_paid.customer")
        assertThat(rows.map { it["channel"] to it["status"] }).containsExactly("WHATSAPP" to "FAILED", "SMS" to "SENT")
        assertThat(rows[1]["fallback_of"]).isEqualTo(rows[0]["id"])
    }

    @Test
    fun `NTF-04 a provider outage never blocks the order flow and failed sends are retried, then given up`() {
        fake.setDown(Channel.WHATSAPP, true)
        fake.setDown(Channel.SMS, true)
        try {
            val order = placePaidOrder()
            sendAll()
            // The order moved on regardless of the messages.
            assertThat(trackedStatus(order)).isEqualTo("ASSIGNED")
            val sms = customerRows(order.orderId, "order_paid.customer").single { it["channel"] == "SMS" }
            assertThat(sms["status"]).isEqualTo("QUEUED")
            assertThat(sms["attempts"]).isEqualTo(1)
            // Retries wait (notifications.retryMinutes); make them due now and run out the tries.
            repeat(2) {
                jdbc.sql("UPDATE notifications SET next_attempt_at = now() WHERE id = :id").param("id", sms["id"]).update()
                sendAll()
            }
            val failed = customerRows(order.orderId, "order_paid.customer").single { it["channel"] == "SMS" }
            assertThat(failed["status"]).isEqualTo("FAILED")
            assertThat(failed["attempts"]).isEqualTo(3)

            // Ops can send it again once the provider is back.
            fake.setDown(Channel.SMS, false)
            postJson("/api/v1/notifications/${failed["id"]}/retry", "", staffBearer())
            sendAll()
            assertThat(deliveredTo(customerPhoneOf(order.orderId)).map { it.channel }).containsExactly(Channel.SMS)
        } finally {
            fake.setDown(Channel.WHATSAPP, false)
            fake.setDown(Channel.SMS, false)
        }
    }

    @Test
    fun `IDN-01 sign-in codes go by SMS and the code is never stored`() {
        val phone = randomPhone()
        val requested = postJson("/api/v1/auth/otp/request", """{"phone":"$phone","purpose":"CUSTOMER"}""", null)
        val code = requested["devCode"].asString()
        val sms = fake.deliveries().single { it.address == "+91$phone" }
        assertThat(sms.channel).isEqualTo(Channel.SMS)
        assertThat(sms.text).startsWith("$code is your sign-in code.")
        val stored =
            jdbc
                .sql("SELECT body FROM notifications WHERE template_key = 'otp.user' AND address = :phone")
                .param("phone", "+91$phone")
                .query(String::class.java)
                .single()
        assertThat(stored).doesNotContain(code).startsWith("•••••• is your sign-in code.")
    }

    @Test
    fun `OPS-02 only admins edit templates, with a reason, and NTF-01 still holds`() {
        val template =
            getJson("/api/v1/notifications/templates", staffBearer())
                .toList()
                .single { it["key"].asString() == "order_paid.customer" && it["language"].asString() == "en" }
        val id = template["id"].asString()
        val admin = staffBearer("admin@microstock.example")
        val good =
            """{"body":"{{brandName}}: order {{orderCode}} confirmed for {{slotLabel}}. {{trackingUrl}}",""" +
                """"smallPrint":"Delivered by Micro Stockist","reason":"Shorter text"}"""
        putTemplate(id, good, staffBearer()).andExpect { status { isForbidden() } }
        putTemplate(id, """{"body":"Order {{orderCode}} confirmed","reason":"x"}""", admin).andExpect { status { isBadRequest() } }
        putTemplate(id, good, admin).andExpect { status { isOk() } }
        val audited =
            jdbc
                .sql("SELECT count(*) FROM audit_log WHERE action = 'notification-template.updated' AND reason = 'Shorter text'")
                .query(Long::class.java)
                .single()
        assertThat(audited).isEqualTo(1)
        putTemplate(
            id,
            """{"body":${objectMapper.writeValueAsString(
                template["body"].asString(),
            )},"smallPrint":"Delivered by Micro Stockist","reason":"Back"}""",
            admin,
        ).andExpect { status { isOk() } }
    }

    @Test
    fun `brand team members can switch WhatsApp off and then get SMS`() {
        val brandUser = signInWithOtp("9810000003", "BRAND")
        fake.reset()
        val saved = putJson("/api/v1/notifications/preferences/me", """{"whatsappEnabled":false,"smsEnabled":true}""", brandUser)
        assertThat(saved["whatsappEnabled"].asBoolean()).isFalse()
        putJson("/api/v1/notifications/preferences/me", """{"whatsappEnabled":false,"smsEnabled":false}""", brandUser, expectOk = false)
        val sku = catalogue.skusOfBrand(PunePilotSeed.BRAND_LITTLE_GHEE_FARM).first()
        publish(
            INVENTORY_MODULE,
            LowStock(sku.id, PunePilotSeed.BRAND_LITTLE_GHEE_FARM, PunePilotSeed.AREA_BANER, 2, 10, PunePilotSeed.CITY_PUNE),
        )
        sendAll()
        assertThat(deliveredTo("+919810000003").map { it.channel }).containsExactly(Channel.SMS)
        putJson("/api/v1/notifications/preferences/me", """{"whatsappEnabled":true,"smsEnabled":true}""", brandUser)
    }

    // --- helpers ---

    /** An event with any payload, for events whose publishing module arrives in a later build step. */
    data class TestEvent(
        override val eventType: String,
        override val aggregateType: String,
        @get:com.fasterxml.jackson.annotation.JsonIgnore val fields: Map<String, Any>,
        override val cityId: CityId? = PunePilotSeed.CITY_PUNE,
    ) : DomainEvent {
        override val aggregateId get() = fields.values.first().toString()

        @com.fasterxml.jackson.annotation.JsonAnyGetter
        fun any(): Map<String, Any> = fields
    }

    private fun publish(
        module: String,
        vararg events: DomainEvent,
    ) {
        tx.executeWithoutResult { events.forEach { outbox.append(module, it) } }
        relayEvents()
    }

    private fun simulate(
        tripId: String,
        fields: String,
    ) {
        postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$tripId",$fields}""", staffBearer())
        relayEvents()
        sendAll()
    }

    private fun sendAll() {
        while (sender.sendDue() > 0) continue
    }

    // Sign-in codes (the customer signs in at checkout) are left out: they have their own test.
    private fun deliveredTo(address: String): List<FakeDelivery> =
        fake.deliveries().filter { it.address == address && !it.text.contains("sign-in code") }

    private fun customerPhoneOf(orderId: String): String =
        jdbc
            .sql("SELECT c.phone FROM orders o JOIN customers c ON c.id = o.customer_id WHERE o.id = :id")
            .param("id", UUID.fromString(orderId))
            .query(String::class.java)
            .single()

    private fun stockistPhone(stockistId: String): String =
        jdbc
            .sql("SELECT phone FROM stockist_profiles WHERE id = :id")
            .param("id", UUID.fromString(stockistId))
            .query(String::class.java)
            .single()

    private fun setStockistLanguage(
        id: StockistId,
        language: String,
    ) {
        jdbc
            .sql("UPDATE stockist_profiles SET preferred_language = :lang WHERE id = :id")
            .param("lang", language)
            .param("id", id.value)
            .update()
    }

    private fun customerRows(
        orderId: String,
        key: String,
    ): List<Map<String, Any?>> =
        jdbc
            .sql(
                "SELECT id, channel, status, attempts, fallback_of FROM notifications " +
                    "WHERE order_id = :id AND template_key = :key ORDER BY created_at, id",
            ).param("id", UUID.fromString(orderId))
            .param("key", key)
            .query()
            .listOfRows()

    private fun putTemplate(
        id: String,
        body: String,
        bearer: String,
    ) = mockMvc.put("/api/v1/notifications/templates/$id") {
        contentType = MediaType.APPLICATION_JSON
        content = body
        header("Authorization", bearer)
    }

    private fun putJson(
        path: String,
        body: String,
        bearer: String,
        expectOk: Boolean = true,
    ): tools.jackson.databind.JsonNode {
        val result =
            mockMvc
                .put(path) {
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                    header("Authorization", bearer)
                }.andExpect { status { if (expectOk) isOk() else isBadRequest() } }
                .andReturn()
        return objectMapper.readTree(result.response.contentAsString)
    }
}
