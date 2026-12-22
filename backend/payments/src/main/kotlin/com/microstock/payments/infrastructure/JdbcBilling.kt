// Brand billing tables: how far a brand is billed, its plan subscriptions, statements and fee invoices.
// Module: payments (module 7). Rules: PAY-03, PAY-04, CAT-05.

package com.microstock.payments.infrastructure

import com.microstock.payments.domain.InvoiceNumbers
import com.microstock.payments.domain.PlanSubscription
import com.microstock.payments.domain.StatementLine
import com.microstock.payments.domain.StatementStatus
import com.microstock.payments.domain.StatementTotals
import com.microstock.payments.domain.StatementWeek
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** An issued statement; its figures never change, only its [status]. */
data class StatementRow(
    val id: UUID,
    val cityId: CityId,
    val brandId: BrandId,
    val plan: String,
    val week: StatementWeek,
    val orderCount: Int,
    val totals: StatementTotals,
    val status: StatementStatus,
    val dueOn: LocalDate,
    val issuedAt: Instant,
    val settledAt: Instant? = null,
    val invoice: InvoiceRow? = null,
)

/** The invoice for a statement's fees. */
data class InvoiceRow(
    val number: String,
    val fees: Money,
    val gst: Money,
    val issuedOn: LocalDate,
)

/** Billing storage. */
@Repository
class JdbcBilling(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /**
     * Locks the brand's billing until the transaction ends, so nothing is booked while a week closes.
     *
     * @param before used when the brand has no billing yet: the day before its first statement week
     * @return the last day already on a statement
     */
    fun lockBilledThrough(
        brandId: BrandId,
        cityId: CityId,
        before: LocalDate,
    ): LocalDate {
        jdbc
            .sql(
                "INSERT INTO brand_accounts (brand_id, city_id, billed_through) VALUES (:brandId, :cityId, :before) " +
                    "ON CONFLICT (brand_id) DO NOTHING",
            ).param("brandId", brandId.value)
            .param("cityId", cityId.value)
            .param("before", before)
            .update()
        return jdbc
            .sql("SELECT billed_through FROM brand_accounts WHERE brand_id = :brandId FOR UPDATE")
            .param("brandId", brandId.value)
            .query(LocalDate::class.java)
            .single()
    }

    /** The last day already on a statement, without locking; null before any billing. */
    fun billedThrough(brandId: BrandId): LocalDate? =
        jdbc
            .sql("SELECT billed_through FROM brand_accounts WHERE brand_id = :brandId")
            .param("brandId", brandId.value)
            .query(LocalDate::class.java)
            .optional()
            .orElse(null)

    /** Closes the brand's books up to [date]. */
    fun setBilledThrough(
        brandId: BrandId,
        date: LocalDate,
    ) {
        jdbc
            .sql("UPDATE brand_accounts SET billed_through = :date WHERE brand_id = :brandId")
            .param("date", date)
            .param("brandId", brandId.value)
            .update()
    }

    /** The brand's plans, oldest first. */
    fun subscriptions(brandId: BrandId): List<PlanSubscription> =
        jdbc
            .sql("SELECT plan, starts_on, first_paid_day FROM plan_subscriptions WHERE brand_id = :brandId ORDER BY starts_on")
            .param("brandId", brandId.value)
            .query { rs, _ ->
                PlanSubscription(
                    rs.getString("plan"),
                    rs.getObject("starts_on", LocalDate::class.java),
                    rs.getObject("first_paid_day", LocalDate::class.java),
                )
            }.list()

    /** Adds a subscription, replacing one that starts on the same day. */
    fun saveSubscription(
        brandId: BrandId,
        cityId: CityId,
        subscription: PlanSubscription,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO plan_subscriptions (brand_id, city_id, plan, starts_on, first_paid_day)
                VALUES (:brandId, :cityId, :plan, :startsOn, :firstPaid)
                ON CONFLICT (brand_id, starts_on) DO UPDATE SET plan = excluded.plan, first_paid_day = excluded.first_paid_day
                """.trimIndent(),
            ).param("brandId", brandId.value)
            .param("cityId", cityId.value)
            .param("plan", subscription.plan)
            .param("startsOn", subscription.startsOn)
            .param("firstPaid", subscription.firstPaidDay)
            .update()
    }

    /** Stores a new statement. */
    fun insert(row: StatementRow) {
        jdbc
            .sql(
                """
                INSERT INTO brand_statements (id, city_id, brand_id, plan, period_start, period_end, order_count, opening_paise,
                    lines, net_paise, status, due_on, issued_at)
                VALUES (:id, :cityId, :brandId, :plan, :start, :end, :orders, :opening,
                    CAST(:lines AS jsonb), :net, :status, :dueOn, :issuedAt)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("brandId", row.brandId.value)
            .param("plan", row.plan)
            .param("start", row.week.start)
            .param("end", row.week.end)
            .param("orders", row.orderCount)
            .param("opening", row.totals.opening.paise)
            .param(
                "lines",
                objectMapper.writeValueAsString(
                    row.totals.lines.entries
                        .associate { (k, v) -> k.name to v.paise },
                ),
            ).param("net", row.totals.net.paise)
            .param("status", row.status.name)
            .param("dueOn", row.dueOn)
            .param("issuedAt", Timestamp.from(row.issuedAt))
            .update()
    }

    /** Stores the fee invoice of [statement] under the next number of its city and financial year. */
    fun insertInvoice(
        statement: StatementRow,
        fees: Money,
        gst: Money,
        issuedOn: LocalDate,
    ) {
        val year = InvoiceNumbers.financialYear(issuedOn)
        val sequence =
            jdbc
                .sql(
                    """
                    INSERT INTO invoice_counters (city_id, financial_year, last_number) VALUES (:cityId, :year, 1)
                    ON CONFLICT (city_id, financial_year) DO UPDATE SET last_number = invoice_counters.last_number + 1
                    RETURNING last_number
                    """.trimIndent(),
                ).param("cityId", statement.cityId.value)
                .param("year", year)
                .query(Int::class.java)
                .single()
        jdbc
            .sql(
                """
                INSERT INTO brand_invoices (id, city_id, brand_id, statement_id, number, fees_paise, gst_paise, issued_on)
                VALUES (:id, :cityId, :brandId, :statement, :number, :fees, :gst, :issuedOn)
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", statement.cityId.value)
            .param("brandId", statement.brandId.value)
            .param("statement", statement.id)
            .param("number", InvoiceNumbers.format(year, sequence))
            .param("fees", fees.paise)
            .param("gst", gst.paise)
            .param("issuedOn", issuedOn)
            .update()
    }

    /** One statement, locked for update when [lock] is true, or null. */
    fun statement(
        id: UUID,
        lock: Boolean = false,
    ): StatementRow? =
        jdbc
            .sql("$SELECT WHERE s.id = :id" + if (lock) " FOR UPDATE OF s" else "")
            .param("id", id)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** A brand's statements, newest first. */
    fun statementsOf(brandId: BrandId): List<StatementRow> =
        jdbc
            .sql("$SELECT WHERE s.brand_id = :brandId ORDER BY s.period_start DESC")
            .param("brandId", brandId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** The city's statements issued most recently, newest week first. */
    fun recent(
        cityId: CityId,
        limit: Int,
    ): List<StatementRow> =
        jdbc
            .sql("$SELECT WHERE s.city_id = :cityId ORDER BY s.period_start DESC, s.issued_at DESC, s.id LIMIT :limit")
            .param("cityId", cityId.value)
            .param("limit", limit)
            .query { rs, _ -> row(rs) }
            .list()

    /** The city's statements in [status], oldest first. */
    fun inStatus(
        cityId: CityId,
        status: StatementStatus,
    ): List<StatementRow> =
        jdbc
            .sql("$SELECT WHERE s.city_id = :cityId AND s.status = :status ORDER BY s.period_start, s.id")
            .param("cityId", cityId.value)
            .param("status", status.name)
            .query { rs, _ -> row(rs) }
            .list()

    /** Marks a statement paid or received. */
    fun settle(
        id: UUID,
        status: StatementStatus,
        at: Instant,
    ) {
        jdbc
            .sql("UPDATE brand_statements SET status = :status, settled_at = :at WHERE id = :id")
            .param("status", status.name)
            .param("at", Timestamp.from(at))
            .param("id", id)
            .update()
    }

    private fun row(rs: ResultSet): StatementRow {
        val lines =
            objectMapper.readTree(rs.getString("lines")).properties().associate { (line, paise) ->
                StatementLine.valueOf(line) to Money(paise.asLong())
            }
        return StatementRow(
            rs.getObject("id", UUID::class.java),
            CityId(rs.getObject("city_id", UUID::class.java)),
            BrandId(rs.getObject("brand_id", UUID::class.java)),
            rs.getString("plan"),
            StatementWeek(rs.getObject("period_start", LocalDate::class.java)),
            rs.getInt("order_count"),
            StatementTotals(Money(rs.getLong("opening_paise")), lines),
            StatementStatus.valueOf(rs.getString("status")),
            rs.getObject("due_on", LocalDate::class.java),
            rs.getTimestamp("issued_at").toInstant(),
            rs.getTimestamp("settled_at")?.toInstant(),
            rs.getString("number")?.let {
                InvoiceRow(
                    it,
                    Money(rs.getLong("fees_paise")),
                    Money(rs.getLong("gst_paise")),
                    rs.getObject("issued_on", LocalDate::class.java),
                )
            },
        )
    }

    private companion object {
        const val SELECT =
            "SELECT s.*, i.number, i.fees_paise, i.gst_paise, i.issued_on FROM brand_statements s " +
                "LEFT JOIN brand_invoices i ON i.statement_id = s.id"
    }
}
