// Database access for stock counts. Module: inventory (module 3). Rule: INV-08.

package com.microstock.inventory.infrastructure

import com.microstock.inventory.domain.StockCountResult
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockBatchId
import com.microstock.shared.api.ids.StockistId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** Monthly (routine) or surprise count. */
enum class CountKind { MONTHLY, SURPRISE }

/** Life cycle of a count. */
enum class CountStatus { OPEN, SUBMITTED, CANCELLED }

/** A count row; the result fields are set on submit. */
data class CountRow(
    val id: UUID,
    val cityId: CityId,
    val stockistId: StockistId,
    val kind: CountKind,
    val status: CountStatus,
    val startedBy: String,
    val result: StockCountResult?,
    val createdAt: Instant,
    val submittedAt: Instant?,
)

/** One batch to count; [expectedUnits] is filled from the ledger when the count is submitted. */
data class CountLineRow(
    val batchId: StockBatchId,
    val position: Int,
    val expectedUnits: Int?,
    val countedUnits: Int?,
)

/** Stock counts and their lines. */
@Repository
class JdbcStockCounts(
    private val jdbc: JdbcClient,
) {
    /** INV-08: the unit accuracy (basis points) of the stockist's latest submitted count, or null if none. */
    fun latestAccuracyBps(stockistId: StockistId): Int? =
        jdbc
            .sql(
                """
                SELECT accuracy_bps FROM stock_counts
                WHERE stockist_id = :id AND status = 'SUBMITTED' AND accuracy_bps IS NOT NULL
                ORDER BY submitted_at DESC LIMIT 1
                """.trimIndent(),
            ).param("id", stockistId.value)
            .query(Int::class.java)
            .optional()
            .orElse(null)

    /** INV-08: unit accuracy (basis points) over the counts submitted in a period, or null if there were none. */
    fun accuracyBps(
        stockistId: StockistId,
        from: Instant,
        until: Instant,
    ): Int? =
        jdbc
            .sql(
                """
                SELECT count(*) AS counts, coalesce(sum(units_expected), 0) AS expected, coalesce(sum(units_off), 0) AS off
                FROM stock_counts
                WHERE stockist_id = :id AND status = 'SUBMITTED' AND submitted_at >= :from AND submitted_at < :until
                """.trimIndent(),
            ).param("id", stockistId.value)
            .param("from", Timestamp.from(from))
            .param("until", Timestamp.from(until))
            .query { rs, _ -> Triple(rs.getInt("counts"), rs.getLong("expected"), rs.getLong("off")) }
            .single()
            .let { (counts, expected, off) ->
                when {
                    counts == 0 -> null
                    expected == 0L -> if (off == 0L) FULL_BPS else 0
                    else -> ((expected - off).coerceAtLeast(0) * FULL_BPS / expected).toInt()
                }
            }

    /** Saves a new open count with the batches to count. */
    fun insert(
        row: CountRow,
        batchIds: List<StockBatchId>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO stock_counts (id, city_id, stockist_id, kind, status, started_by)
                VALUES (:id, :cityId, :stockistId, :kind, 'OPEN', :startedBy)
                """.trimIndent(),
            ).param("id", row.id)
            .param("cityId", row.cityId.value)
            .param("stockistId", row.stockistId.value)
            .param("kind", row.kind.name)
            .param("startedBy", row.startedBy)
            .update()
        batchIds.forEachIndexed { i, batch ->
            jdbc
                .sql("INSERT INTO stock_count_lines (count_id, batch_id, city_id, position) VALUES (:id, :batch, :cityId, :position)")
                .param("id", row.id)
                .param("batch", batch.value)
                .param("cityId", row.cityId.value)
                .param("position", i)
                .update()
        }
    }

    /** One count, or null; [forUpdate] locks it so it is submitted once. */
    fun find(
        id: UUID,
        forUpdate: Boolean = false,
    ): CountRow? =
        jdbc
            .sql("SELECT * FROM stock_counts WHERE id = :id" + if (forUpdate) " FOR UPDATE" else "")
            .param("id", id)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** The stockist's open count, if any (at most one, by a unique index). */
    fun openFor(stockistId: StockistId): CountRow? =
        jdbc
            .sql("SELECT * FROM stock_counts WHERE stockist_id = :id AND status = 'OPEN'")
            .param("id", stockistId.value)
            .query { rs, _ -> row(rs) }
            .optional()
            .orElse(null)

    /** IDN-03: one stockist's counts, newest first. */
    fun forStockist(stockistId: StockistId): List<CountRow> =
        jdbc
            .sql("SELECT * FROM stock_counts WHERE stockist_id = :id ORDER BY created_at DESC LIMIT 24")
            .param("id", stockistId.value)
            .query { rs, _ -> row(rs) }
            .list()

    /** The lines of a count, in counting order. */
    fun lines(id: UUID): List<CountLineRow> =
        jdbc
            .sql("SELECT * FROM stock_count_lines WHERE count_id = :id ORDER BY position")
            .param("id", id)
            .query { rs, _ ->
                CountLineRow(
                    StockBatchId(rs.getObject("batch_id", UUID::class.java)),
                    rs.getInt("position"),
                    rs.getObject("expected_units") as Int?,
                    rs.getObject("counted_units") as Int?,
                )
            }.list()

    /** Saves the expected and counted units of one line. */
    fun recordLine(
        id: UUID,
        batchId: StockBatchId,
        expected: Int,
        counted: Int,
    ) {
        jdbc
            .sql(
                "UPDATE stock_count_lines SET expected_units = :expected, counted_units = :counted " +
                    "WHERE count_id = :id AND batch_id = :batch",
            ).param("id", id)
            .param("batch", batchId.value)
            .param("expected", expected)
            .param("counted", counted)
            .update()
    }

    /** INV-08: closes the count with its score. */
    fun submit(
        id: UUID,
        result: StockCountResult,
        submittedBy: String,
    ) {
        jdbc
            .sql(
                """
                UPDATE stock_counts SET status = 'SUBMITTED', submitted_by = :by, submitted_at = now(), lines_total = :total,
                       lines_matching = :matching, units_expected = :expected, units_counted = :counted,
                       units_off = :off, accuracy_bps = :accuracy
                WHERE id = :id
                """.trimIndent(),
            ).param("id", id)
            .param("by", submittedBy)
            .param("total", result.linesTotal)
            .param("matching", result.linesMatching)
            .param("expected", result.unitsExpected)
            .param("counted", result.unitsCounted)
            .param("off", result.unitsOff)
            .param("accuracy", result.accuracyBps)
            .update()
    }

    private fun row(rs: ResultSet): CountRow {
        val submitted = rs.getString("status") == CountStatus.SUBMITTED.name
        return CountRow(
            id = rs.getObject("id", UUID::class.java),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            stockistId = StockistId(rs.getObject("stockist_id", UUID::class.java)),
            kind = CountKind.valueOf(rs.getString("kind")),
            status = CountStatus.valueOf(rs.getString("status")),
            startedBy = rs.getString("started_by"),
            result =
                if (submitted) {
                    StockCountResult(
                        rs.getInt("lines_total"),
                        rs.getInt("lines_matching"),
                        rs.getInt("units_expected"),
                        rs.getInt("units_counted"),
                        rs.getInt("units_off"),
                        rs.getInt("accuracy_bps"),
                    )
                } else {
                    null
                },
            createdAt = rs.getTimestamp("created_at").toInstant(),
            submittedAt = rs.getTimestamp("submitted_at")?.toInstant(),
        )
    }

    private companion object {
        const val FULL_BPS = 10_000
    }
}
