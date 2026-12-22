// Stockist earnings, payouts and payout runs. Module: payments (module 7). Rules: PAY-05, OPS-02, RPT-01.

package com.microstock.payments.infrastructure

import com.microstock.payments.domain.Earnings
import com.microstock.payments.domain.EarningsLine
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.Timestamp
import java.time.Instant
import java.time.YearMonth
import java.util.UUID

/** A stockist's month as frozen by its payout run (RPT-01). */
data class EarningsRow(
    val id: UUID,
    val cityId: CityId,
    val stockistId: StockistId,
    val month: YearMonth,
    val packedOrders: Int,
    val accuracyBps: Int?,
    val onTimeBps: Int?,
    val unitsStored: Int,
    val earnings: Earnings,
    val appliedSettings: Map<String, String?>,
    val finalisedAt: Instant,
)

/** A payout attempt; a failed one is tried again by the next run. */
data class PayoutRow(
    val id: UUID,
    val cityId: CityId,
    val brandId: BrandId?,
    val stockistId: StockistId?,
    val referenceId: UUID,
    val amount: Money,
    val sent: Boolean,
    val gateway: String,
    val gatewayRef: String?,
    val failure: String?,
    val runId: UUID,
    val updatedAt: Instant,
)

/** A payout run as shown in the ops console. */
data class PayoutRunRow(
    val id: UUID,
    val cityId: CityId,
    val kind: String,
    val period: String,
    val reason: String,
    val runBy: String,
    val sentCount: Int,
    val failedCount: Int,
    val total: Money,
    val createdAt: Instant,
)

/** Earnings and payouts storage. */
@Repository
class JdbcPayouts(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /** Freezes a month's earnings. */
    fun insertEarnings(row: EarningsRow) {
        jdbc
            .sql(
                """
                INSERT INTO stockist_earnings (id, city_id, stockist_id, month, packed_orders, accuracy_bps, on_time_bps,
                    units_stored, lines, applied_settings, gross_paise, tds_paise, net_paise, finalised_at)
                VALUES (:id, :cityId, :stockistId, :month, :packed, :accuracy, :onTime,
                    :units, CAST(:lines AS jsonb), CAST(:settings AS jsonb), :gross, :tds, :net, :at)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("stockistId", row.stockistId.value)
            .param("month", row.month.atDay(1))
            .param("packed", row.packedOrders)
            .param("accuracy", row.accuracyBps)
            .param("onTime", row.onTimeBps)
            .param("units", row.unitsStored)
            .param(
                "lines",
                objectMapper.writeValueAsString(
                    row.earnings.lines.entries
                        .associate { (k, v) -> k.name to v.paise },
                ),
            ).param("settings", objectMapper.writeValueAsString(row.appliedSettings))
            .param("gross", row.earnings.gross.paise)
            .param("tds", row.earnings.tds.paise)
            .param("net", row.earnings.net.paise)
            .param("at", Timestamp.from(row.finalisedAt))
            .update()
    }

    /** The frozen earnings of a month, or null while the month has not been paid. */
    fun earnings(
        stockistId: StockistId,
        month: YearMonth,
    ): EarningsRow? =
        jdbc
            .sql("SELECT * FROM stockist_earnings WHERE stockist_id = :stockistId AND month = :month")
            .param("stockistId", stockistId.value)
            .param("month", month.atDay(1))
            .query { rs, _ ->
                EarningsRow(
                    rs.getObject("id", UUID::class.java),
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    stockistId,
                    month,
                    rs.getInt("packed_orders"),
                    rs.getObject("accuracy_bps") as Int?,
                    rs.getObject("on_time_bps") as Int?,
                    rs.getInt("units_stored"),
                    Earnings(
                        objectMapper.readTree(rs.getString("lines")).properties().associate { (line, paise) ->
                            EarningsLine.valueOf(line) to Money(paise.asLong())
                        },
                        Money(rs.getLong("tds_paise")),
                    ),
                    objectMapper.readTree(rs.getString("applied_settings")).properties().associate { (key, value) ->
                        key to if (value.isNull) null else value.asString()
                    },
                    rs.getTimestamp("finalised_at").toInstant(),
                )
            }.optional()
            .orElse(null)

    /** The payout for a statement or a month's earnings, or null before the first attempt. */
    fun payoutFor(referenceId: UUID): PayoutRow? =
        jdbc
            .sql("SELECT * FROM payouts WHERE reference_id = :reference")
            .param("reference", referenceId)
            .query { rs, _ ->
                PayoutRow(
                    rs.getObject("id", UUID::class.java),
                    CityId(rs.getObject("city_id", UUID::class.java)),
                    rs.getObject("brand_id", UUID::class.java)?.let(::BrandId),
                    rs.getObject("stockist_id", UUID::class.java)?.let(::StockistId),
                    referenceId,
                    Money(rs.getLong("amount_paise")),
                    rs.getString("status") == "SENT",
                    rs.getString("gateway"),
                    rs.getString("gateway_ref"),
                    rs.getString("failure"),
                    rs.getObject("run_id", UUID::class.java),
                    rs.getTimestamp("updated_at").toInstant(),
                )
            }.optional()
            .orElse(null)

    /** Records an attempt; a retry updates the failed attempt before it. */
    fun savePayout(row: PayoutRow) {
        jdbc
            .sql(
                """
                INSERT INTO payouts (id, city_id, brand_id, stockist_id, reference_id, amount_paise, status, gateway, gateway_ref,
                    failure, run_id, updated_at)
                VALUES (:id, :cityId, :brandId, :stockistId, :reference, :amount, :status, :gateway, :ref, :failure, :run, :at)
                ON CONFLICT (reference_id) DO UPDATE SET status = excluded.status, gateway = excluded.gateway,
                    gateway_ref = excluded.gateway_ref, failure = excluded.failure, run_id = excluded.run_id,
                    updated_at = excluded.updated_at
                WHERE payouts.status = 'FAILED'
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("brandId", row.brandId?.value)
            .param("stockistId", row.stockistId?.value)
            .param("reference", row.referenceId)
            .param("amount", row.amount.paise)
            .param("status", if (row.sent) "SENT" else "FAILED")
            .param("gateway", row.gateway)
            .param("ref", row.gatewayRef)
            .param("failure", row.failure)
            .param("run", row.runId)
            .param("at", Timestamp.from(row.updatedAt))
            .update()
    }

    /** Holds off a second payout run in the city until the transaction ends. */
    fun lockRuns(cityId: CityId) {
        jdbc
            .sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
            .param("key", "payout-run:${cityId.value}")
            .query { _, _ -> true }
            .single()
    }

    /** Records a finished run. */
    fun insertRun(row: PayoutRunRow) {
        jdbc
            .sql(
                """
                INSERT INTO payout_runs (id, city_id, kind, period, reason, run_by, sent_count, failed_count, total_paise, created_at)
                VALUES (:id, :cityId, :kind, :period, :reason, :runBy, :sent, :failed, :total, :at)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("kind", row.kind)
            .param("period", row.period)
            .param("reason", row.reason)
            .param("runBy", row.runBy)
            .param("sent", row.sentCount)
            .param("failed", row.failedCount)
            .param("total", row.total.paise)
            .param("at", Timestamp.from(row.createdAt))
            .update()
    }

    /** The city's latest runs, newest first. */
    fun recentRuns(
        cityId: CityId,
        limit: Int,
    ): List<PayoutRunRow> =
        jdbc
            .sql("SELECT * FROM payout_runs WHERE city_id = :cityId ORDER BY created_at DESC LIMIT :limit")
            .param("cityId", cityId.value)
            .param("limit", limit)
            .query { rs, _ ->
                PayoutRunRow(
                    rs.getObject("id", UUID::class.java),
                    cityId,
                    rs.getString("kind"),
                    rs.getString("period"),
                    rs.getString("reason"),
                    rs.getString("run_by"),
                    rs.getInt("sent_count"),
                    rs.getInt("failed_count"),
                    Money(rs.getLong("total_paise")),
                    rs.getTimestamp("created_at").toInstant(),
                )
            }.list()
}
