// Build step 8's check: one simulated month (November 2026) produces correct statements and payouts.
// Orders are placed, paid and packed through the real endpoints, then moved into November in the database.
// Rules: PAY-01 to PAY-05, PAY-07, ORD-05, OPS-01, OPS-02, RPT-01.

package com.microstock.app.payments

import com.microstock.app.dispatch.DispatchTestSupport
import com.microstock.orders.api.ImportOrderLine
import com.microstock.orders.api.ImportOrderRequest
import com.microstock.orders.api.OrdersApi
import com.microstock.payments.application.StatementService
import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// Its own property gives this class its own database: it moves seeded brands and stock into the past.
@TestPropertySource(properties = ["microstock.test.database=step-8"])
class MilestoneStep8IT : DispatchTestSupport() {
    @Autowired lateinit var jdbc: JdbcTemplate

    @Autowired lateinit var statements: StatementService

    @Autowired lateinit var orders: OrdersApi

    @Autowired lateinit var transactions: TransactionTemplate

    private val city = PunePilotSeed.CITY_PUNE.toString()
    private val admin by lazy { staffBearer("admin@microstock.example") }

    /** When the seeded brands and stockists joined, before anything is billed. */
    @BeforeEach
    fun joinedInThePast() {
        verifiedOn(PunePilotSeed.BRAND_MONSOON_MILL, "2026-10-15")
        verifiedOn(PunePilotSeed.BRAND_SAFFRON_HEARTH, "2026-11-02")
        verifiedOn(PunePilotSeed.BRAND_LITTLE_GHEE_FARM, "2026-11-02")
        approvedOn(PunePilotSeed.STOCKIST_1, "2026-11-16")
        approvedOn(PunePilotSeed.STOCKIST_2, "2026-09-01")
    }

    @Test
    fun `one simulated month produces correct statements and payouts (PAY-02, PAY-03, PAY-04, PAY-05)`() {
        val monsoon = PunePilotSeed.BRAND_MONSOON_MILL
        val stockist = PunePilotSeed.STOCKIST_2

        val (first, late) = novemberOrders(stockist)

        while (statements.closeNextWeek(monsoon)) continue
        val brand = signInWithOtp("9810000002", "BRAND")
        val billing = getJson("/api/v1/brands/$monsoon/statements", brand)
        val byWeek = billing["statements"].toList().associateBy { it["periodStart"].asString() }

        // ₹1,725 of products + ₹118 delivery − 10 % − 2 × ₹15 − 2 × ₹59. The late refund is our cost.
        val week1 = byWeek.getValue("2026-11-02")
        assertThat(lines(week1)).isEqualTo(
            mapOf(
                "SALES" to 172_500L,
                "CUSTOMER_DELIVERY" to 11_800L,
                "COMMISSION" to -17_250L,
                "ORDER_FEE" to -3_000L,
                "DELIVERY_FEE" to -11_800L,
            ),
        )
        assertThat(week1["netPaise"].asLong()).isEqualTo(152_250)
        assertThat(week1["status"].asString()).isEqualTo("SCHEDULED")
        assertThat(week1["dueOn"].asString()).isEqualTo("2026-11-10")
        assertThat(week1["orderCount"].asInt()).isEqualTo(2)

        laterWeeks(byWeek, novemberUnits("brand_id", monsoon.value))

        val detail = getJson("/api/v1/brands/$monsoon/statements/${week1["id"].asString()}", brand)
        assertThat(texts(detail["orders"], "orderId")).containsExactlyInAnyOrder(first, late)
        assertThat(detail["statement"]["invoice"]["number"].asString()).startsWith("MS/")

        payoutsRun(monsoon.value.toString(), stockist, brand)
    }

    private fun laterWeeks(
        byWeek: Map<String, JsonNode>,
        units: Long,
    ) {
        // The free month ended on 14 November, so 16 of 30 days of ₹799 are charged (PAY-03).
        val week2 = byWeek.getValue("2026-11-09")
        assertThat(lines(week2)["PLAN_FEE"]).isEqualTo(-42_613)
        assertThat(lines(week2)["REFUNDS"]).isEqualTo(-10_000)
        assertThat(week2["netPaise"].asLong()).isEqualTo(-2_363)
        assertThat(week2["status"].asString()).isEqualTo("CARRIED")

        assertThat(byWeek).doesNotContainKey("2026-11-16")
        val week4 = byWeek.getValue("2026-11-23")
        assertThat(week4["openingPaise"].asLong()).isEqualTo(-2_363)
        assertThat(week4["netPaise"].asLong()).isEqualTo(50_250 - 2_363)

        // November's storage, ₹3 per unit a month for the 15 days held, falls in the week the month ends (PAY-02).
        val week5 = byWeek.getValue("2026-11-30")
        assertThat(lines(week5)["STORAGE"]).isEqualTo(-units * 150)
        assertThat(lines(week5)["PLAN_FEE"]).isEqualTo(-79_900)
    }

    /** Four delivered orders and a cancelled one; returns the IDs of the two in the first week. */
    private fun novemberOrders(stockist: StockistId): Pair<String, String> {
        // Millet Starter Pack, ₹575 a unit; this brand's customers pay the ₹59 delivery fee.
        val first = deliveredOrder("monsoon-mill", MILLET_PACK, 1, "2026-11-04", stockist)
        val late = deliveredOrder("monsoon-mill", MILLET_PACK, 2, "2026-11-05", stockist)
        refund(late, 5_900, "NETWORK")
        val damaged = deliveredOrder("monsoon-mill", MILLET_PACK, 1, "2026-11-11", stockist)
        refund(damaged, 10_000, "BRAND")
        deliveredOrder("monsoon-mill", MILLET_PACK, 1, "2026-11-24", stockist)
        // Cancelled after its delivery fee was refunded: the brand sees none of it.
        val cancelled = placePaidOrder("monsoon-mill", 1, index("monsoon-mill", MILLET_PACK)).orderId
        postJson("/api/v1/orders/$cancelled/refund-delivery-fee", """{"reason":"Rider late"}""", staffBearer())
        postJson("/api/v1/orders/$cancelled/cancel", """{"reason":"Customer changed their mind"}""", staffBearer())
        relayEvents()
        stockInNovember()
        count(stockist)
        return first to late
    }

    private fun payoutsRun(
        monsoon: String,
        stockist: StockistId,
        brand: String,
    ) {
        // OPS-02: ops can't run payouts; OPS-01: an admin needs a reason.
        val brands = """{"cityId":"$city","kind":"BRANDS","reason":"Weekly payout"}"""
        postRaw("/api/v1/payouts/run", brands, staffBearer()).andExpect { status { isForbidden() } }
        postRaw(
            "/api/v1/payouts/run",
            """{"cityId":"$city","kind":"BRANDS","reason":" "}""",
            admin,
        ).andExpect { status { is4xxClientError() } }
        assertThat(postJson("/api/v1/payouts/run", brands, admin)["sentCount"].asInt()).isGreaterThanOrEqualTo(2)
        assertThat(postJson("/api/v1/payouts/run", brands, admin)["sentCount"].asInt()).isZero()
        val statuses = getJson("/api/v1/brands/$monsoon/statements", brand)["statements"].toList()
        assertThat(statuses.filter { it["periodStart"].asString() in setOf("2026-11-02", "2026-11-23") }.map { it["status"].asString() })
            .containsOnly("PAID")

        // PAY-05: ₹1,200 + 4 × ₹15 + 4 × ₹5 + storage at ₹2 per unit for 15 of 30 days, less 2 % in whole rupees.
        val gross = 120_000 + 4 * 1_500 + 4 * 500 + novemberUnits("stockist_id", stockist.value) * 100
        val estimate = getJson("/api/v1/stockists/$stockist/earnings?month=2026-11", stockistBearer(stockist.toString()))
        assertThat(estimate["status"].asString()).isEqualTo("ESTIMATE")
        assertThat(estimate["grossPaise"].asLong()).isEqualTo(gross)
        val run = """{"cityId":"$city","kind":"STOCKISTS","month":"2026-11","reason":"November pay"}"""
        assertThat(postJson("/api/v1/payouts/run", run, admin)["failedCount"].asInt()).isZero()
        assertThat(postJson("/api/v1/payouts/run", run, admin)["sentCount"].asInt()).isZero()

        // RPT-01: a paid month stays as it was when a rate changes.
        setting("stockist.perOrderPay", "9900")
        val paid = getJson("/api/v1/stockists/$stockist/earnings?month=2026-11", stockistBearer(stockist.toString()))
        setting("stockist.perOrderPay", "1500")
        assertThat(paid["status"].asString()).isEqualTo("PAID")
        assertThat(paid["grossPaise"].asLong()).isEqualTo(gross)
        assertThat(paid["tdsPaise"].asLong()).isEqualTo((gross * 2 / 100 + 50) / 100 * 100)

        // The stockist approved on 16 November is topped up to half of ₹3,000.
        val joined = getJson("/api/v1/finance/stockist-earnings?cityId=$city&month=2026-11", staffBearer())
        assertThat(joined.toList().single { it["stockistId"].asString() == PunePilotSeed.STOCKIST_1.toString() }["grossPaise"].asLong())
            .isEqualTo(150_000)

        relayEvents() // statement and payout messages (NTF-01)
        val finance = getJson("/api/v1/finance?cityId=$city", staffBearer())
        assertThat(finance["ledgerBalanced"].asBoolean()).isTrue()
        val accounts = finance["accounts"].toList().associate { it["account"].asString() to it["balancePaise"].asLong() }
        assertThat(accounts["TDS_PAYABLE"]).isNegative()
        // Only the late delivery cost us anything: the cancelled order's payment went back whole.
        assertThat(refundCost(monsoon)).isEqualTo(5_900)
        assertThat(messages("payout_sent.stockist")).isEqualTo(2) // the third stockist joined after November
        assertThat(messages("statement_issued.brand")).isPositive()
    }

    @Test
    fun `the payment collector and GST switches change the statement, not the code (PAY-07)`() {
        val saffron = PunePilotSeed.BRAND_SAFFRON_HEARTH
        // Snack Box, ₹899: over ₹750, so the brand pays the ₹59 delivery fee.
        deliveredOrder("saffron-hearth", SNACK_BOX, 1, "2026-11-04")
        setting("payments.storefrontCollector", "BRAND")
        val collectedByBrand = deliveredOrder("saffron-hearth", SNACK_BOX, 1, "2026-11-11")
        setting("gst.ecommerceOperator", "ON")
        setting("gst.onFeesPct", "1800")
        try {
            repeat(2) { statements.closeNextWeek(saffron) }
        } finally {
            setting("payments.storefrontCollector", "NETWORK")
            setting("gst.ecommerceOperator", "OFF")
            setting("gst.onFeesPct", null)
        }
        val brand = signInWithOtp("9810000001", "BRAND")

        fun week(start: String) =
            getJson("/api/v1/brands/$saffron/statements", brand)["statements"].toList().single { it["periodStart"].asString() == start }
        val first = week("2026-11-02")
        val second = week("2026-11-09")

        assertThat(lines(first)).isEqualTo(
            mapOf(
                "SALES" to 89_900L,
                "COMMISSION" to -8_990L,
                "ORDER_FEE" to -1_500L,
                "DELIVERY_FEE" to -5_900L,
                "GST_ON_FEES" to -2_950L,
                "GST_TCS" to -450L,
            ),
        )
        assertThat(first["status"].asString()).isEqualTo("SCHEDULED")
        // The brand's own account got this sale: no sales, no tax at source, only an invoice for our fees.
        assertThat(lines(second).keys).containsExactlyInAnyOrder("COMMISSION", "ORDER_FEE", "DELIVERY_FEE", "GST_ON_FEES")
        assertThat(second["netPaise"].asLong()).isEqualTo(-19_340)
        assertThat(second["status"].asString()).isEqualTo("DUE")
        assertThat(second["invoice"]["totalPaise"].asLong()).isEqualTo(19_340)

        // A refund we bear is owed to the brand, in the running week: closed statements never change (PAY-01).
        while (statements.closeNextWeek(saffron)) continue
        refund(collectedByBrand, 5_900, "NETWORK")
        assertThat(getJson("/api/v1/brands/$saffron/statements", brand)["current"]["refundsPaise"].asLong()).isEqualTo(5_900)
        assertThat(week("2026-11-09")).isEqualTo(second)
    }

    @Test
    fun `a Fulfil brand is invoiced its fees, and ops record the payment (PAY-03, PAY-04)`() {
        val ghee = PunePilotSeed.BRAND_LITTLE_GHEE_FARM
        val sku = SkuId(UUID.nameUUIDFromBytes("sku:8900000000031".toByteArray()))
        val imported =
            orders.importOrder(
                ImportOrderRequest(
                    ghee,
                    PunePilotSeed.CITY_PUNE,
                    "shop-order-step8",
                    "shop-customer-step8",
                    "+91" + randomPhone(),
                    "Asha",
                    "B-402",
                    "Sai Heights, Baner Road",
                    null,
                    GeoPoint(BANER_LAT, BANER_LNG),
                    "SAME_DAY",
                    null,
                    "Shop order",
                    listOf(ImportOrderLine(sku, 1, Money.ofRupees(1_099))),
                ),
            )
        relayEvents()
        moveToNovember(imported.orderId.toString(), "2026-11-05", null)
        statements.closeNextWeek(ghee)

        val brand = signInWithOtp("9810000003", "BRAND")
        val statement = getJson("/api/v1/brands/$ghee/statements", brand)["statements"].single()
        assertThat(lines(statement)).isEqualTo(
            mapOf("COMMISSION" to -9_891L, "ORDER_FEE" to -1_800L, "DELIVERY_FEE" to -5_900L, "PLAN_FEE" to -725_000L),
        )
        assertThat(statement["status"].asString()).isEqualTo("DUE")

        val path = "/api/v1/statements/${statement["id"].asString()}/received"
        postRaw(path, """{"reason":"x"}""", brand).andExpect { status { isForbidden() } }
        assertThat(postJson(path, """{"reason":"NEFT received"}""", staffBearer())["status"].asString()).isEqualTo("RECEIVED")
        postRaw(path, """{"reason":"NEFT received"}""", staffBearer()).andExpect { status { is4xxClientError() } }
    }

    @Test
    fun `a delivery reported by the carrier is billed at the order's own rates (PAY-02, ORD-05)`() {
        val order = placePaidOrder("monsoon-mill", 1, index("monsoon-mill", MILLET_PACK)).orderId
        setting("plan.storefront.commissionPct", "2000")
        try {
            val slot = pack(order)["slotId"].asString()
            relayEvents()
            val trip = planAndBook(slot, order)
            listOf("PICKED_UP", "DELIVERED").forEach {
                postJson("/api/v1/carriers/fake/simulate", """{"tripId":"$trip","status":"$it"}""", staffBearer())
                relayEvents()
            }
        } finally {
            setting("plan.storefront.commissionPct", "1000")
        }
        val commission =
            jdbc.queryForObject(
                "SELECT sum(e.credit_paise) FROM ledger_entries e JOIN ledger_transactions t ON t.id = e.transaction_id " +
                    "WHERE t.order_id = ?::uuid AND e.account = 'COMMISSION_INCOME'",
                Long::class.java,
                order,
            )
        assertThat(commission).isEqualTo(5_750)
    }

    @Test
    fun `the database refuses unbalanced or changed ledger entries (PAY-01)`() {
        val order = placePaidOrder()
        assertThatThrownBy { jdbc.update("UPDATE ledger_entries SET debit_paise = debit_paise + 1 WHERE debit_paise > 0") }
            .hasMessageContaining("append-only")
        assertThatThrownBy {
            transactions.execute {
                jdbc.update(
                    """
                    INSERT INTO ledger_entries (id, city_id, transaction_id, account, debit_paise)
                    SELECT gen_random_uuid(), city_id, id, 'GATEWAY', 100 FROM ledger_transactions WHERE order_id = ?::uuid
                    """.trimIndent(),
                    order.orderId,
                )
            }
        }.hasStackTraceContaining("does not balance")
    }

    @Test
    fun `a stockist sees only their own earnings, and brands no earnings or finance (IDN-03)`() {
        val other = stockistBearer(PunePilotSeed.STOCKIST_1.toString())
        val brand = signInWithOtp(randomPhone(), "BRAND")
        listOf(
            "/api/v1/stockists/${PunePilotSeed.STOCKIST_3}/earnings" to other,
            "/api/v1/finance?cityId=$city" to other,
            "/api/v1/finance/stockist-earnings?cityId=$city" to brand,
        ).forEach { (path, bearer) ->
            mockMvc.get(path) { header("Authorization", bearer) }.andExpect { status { isForbidden() } }
        }
    }

    private fun lines(statement: JsonNode): Map<String, Long> =
        statement["lines"].toList().associate { it["line"].asString() to it["amountPaise"].asLong() }

    private fun index(
        slug: String,
        product: String,
    ): Int = getJson("/api/v1/storefront/$slug", null)["products"].toList().indexOfFirst { it["name"].asString() == product }

    /** A paid order delivered at noon on [date], packed that morning by [stockist] when given. */
    private fun deliveredOrder(
        slug: String,
        product: String,
        quantity: Int,
        date: String,
        stockist: StockistId? = null,
    ): String {
        val order = placePaidOrder(slug, quantity, index(slug, product)).orderId
        pack(order)
        relayEvents()
        moveToNovember(order, date, stockist)
        return order
    }

    private fun moveToNovember(
        order: String,
        date: String,
        stockist: StockistId?,
    ) {
        jdbc.update("UPDATE orders SET status = 'DELIVERED' WHERE id = ?::uuid", order)
        jdbc.update(
            """
            INSERT INTO order_status_history (id, city_id, order_id, status, at)
            SELECT gen_random_uuid(), city_id, id, 'DELIVERED', ?::timestamptz FROM orders WHERE id = ?::uuid
            """.trimIndent(),
            "${date}T12:00:00+05:30",
            order,
        )
        if (stockist == null) return
        jdbc.update(
            "UPDATE assignments SET stockist_id = ?, packed_at = ?::timestamptz, pack_deadline = ?::timestamptz " +
                "WHERE order_id = ?::uuid AND status = 'PACKED'",
            stockist.value,
            "${date}T09:00:00+05:30",
            "${date}T10:00:00+05:30",
            order,
        )
    }

    /** All stock arrives on 16 November and what was sold leaves on the 20th. */
    private fun stockInNovember() {
        jdbc.execute("ALTER TABLE stock_movements DISABLE TRIGGER USER")
        jdbc.update(
            """
            UPDATE stock_movements SET occurred_at = CASE WHEN on_hand_delta > 0 THEN '2026-11-16T10:00:00+05:30'::timestamptz
                ELSE '2026-11-20T10:00:00+05:30'::timestamptz END
            """.trimIndent(),
        )
        jdbc.execute("ALTER TABLE stock_movements ENABLE TRIGGER USER")
    }

    private fun novemberUnits(
        column: String,
        id: UUID,
    ): Long =
        requireNotNull(
            jdbc.queryForObject(
                "SELECT sum(m.on_hand_delta) FROM stock_movements m JOIN stock_batches b ON b.id = m.batch_id " +
                    "WHERE b.$column = ? AND m.occurred_at < '2026-12-01T00:00:00+05:30'",
                Long::class.java,
                id,
            ),
        )

    private fun count(stockist: StockistId) {
        jdbc.update(
            """
            INSERT INTO stock_counts (id, city_id, stockist_id, kind, status, started_by, units_expected, units_off, submitted_at)
            VALUES (gen_random_uuid(), ?, ?, 'MONTHLY', 'SUBMITTED', 'test', 100, 1, '2026-11-25T10:00:00+05:30')
            """.trimIndent(),
            PunePilotSeed.CITY_PUNE.value,
            stockist.value,
        )
    }

    private fun verifiedOn(
        brand: BrandId,
        date: String,
    ) = jdbc.update("UPDATE brands SET verified_at = ? WHERE id = ?", noon(date), brand.value)

    private fun approvedOn(
        stockist: StockistId,
        date: String,
    ) = jdbc.update("UPDATE stockist_profiles SET approved_at = ? WHERE id = ?", noon(date), stockist.value)

    private fun noon(date: String) =
        java.sql.Timestamp.from(
            LocalDate
                .parse(date)
                .atTime(12, 0)
                .atZone(ZoneId.of("Asia/Kolkata"))
                .toInstant(),
        )

    private fun refund(
        order: String,
        paise: Long,
        chargedTo: String,
    ) = postJson(
        "/api/v1/payments/$order/refund",
        """{"amountPaise":$paise,"chargedTo":"$chargedTo","reason":"Test refund"}""",
        staffBearer(),
    )

    private fun setting(
        key: String,
        value: String?,
    ) {
        mockMvc
            .put("/api/v1/settings/$key") {
                contentType = MediaType.APPLICATION_JSON
                content = objectMapper.writeValueAsString(mapOf("value" to value, "reason" to "Step 8 test"))
                header("Authorization", admin)
            }.andExpect { status { isOk() } }
    }

    private fun refundCost(brand: String): Long =
        requireNotNull(
            jdbc.queryForObject(
                "SELECT sum(e.debit_paise - e.credit_paise) FROM ledger_entries e JOIN ledger_transactions t ON t.id = e.transaction_id " +
                    "WHERE e.account = 'REFUND_COST' AND t.brand_id = ?::uuid",
                Long::class.java,
                brand,
            ),
        )

    private fun messages(template: String): Int =
        requireNotNull(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE template_key = ?", Int::class.java, template))

    private companion object {
        const val MILLET_PACK = "Millet Starter Pack"
        const val SNACK_BOX = "Saffron Hearth Snack Box"
    }
}
