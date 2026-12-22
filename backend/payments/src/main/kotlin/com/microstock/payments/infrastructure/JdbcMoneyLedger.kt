// The money ledger's tables: append a balanced transaction, and read balances and statement lines back
// from the entries. Module: payments (module 7). Rules: PAY-01, PAY-04.

package com.microstock.payments.infrastructure

import com.microstock.payments.domain.Account
import com.microstock.payments.domain.LedgerTransaction
import com.microstock.payments.domain.StatementLine
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.util.UUID

/** An order's amounts on a statement. */
data class StatementOrderRow(
    val orderId: OrderId,
    val note: String,
    val date: LocalDate,
    val lines: Map<StatementLine, Money>,
)

/** Append-only ledger storage (a database trigger refuses updates and deletes). */
@Repository
class JdbcMoneyLedger(
    private val jdbc: JdbcClient,
) {
    /**
     * Books [transaction] unless the same kind and reference was booked before.
     *
     * @return true if it was booked now
     */
    fun post(transaction: LedgerTransaction): Boolean {
        if (transaction.entries.isEmpty()) return false
        val id = UUID.randomUUID()
        val inserted =
            jdbc
                .sql(
                    """
                    INSERT INTO ledger_transactions (id, city_id, kind, reference_id, brand_id, stockist_id, order_id, accounting_date, note)
                    VALUES (:id, :cityId, :kind, :reference, :brandId, :stockistId, :orderId, :date, :note)
                    ON CONFLICT (kind, reference_id) DO NOTHING
                    """.trimIndent(),
                ).param("id", id)
                .param("cityId", transaction.cityId.value)
                .param("kind", transaction.kind)
                .param("reference", transaction.referenceId)
                .param("brandId", transaction.brandId?.value)
                .param("stockistId", transaction.stockistId?.value)
                .param("orderId", transaction.orderId?.value)
                .param("date", transaction.date)
                .param("note", transaction.note)
                .update()
        if (inserted == 0) return false
        transaction.entries.forEach { entry ->
            jdbc
                .sql(
                    """
                    INSERT INTO ledger_entries (id, city_id, transaction_id, account, line, debit_paise, credit_paise)
                    VALUES (:id, :cityId, :transaction, :account, :line, :debit, :credit)
                    """.trimIndent(),
                ).param("id", UUID.randomUUID())
                .param("cityId", transaction.cityId.value)
                .param("transaction", id)
                .param("account", entry.account.name)
                .param("line", entry.line)
                .param("debit", maxOf(entry.debit, Money.ZERO).paise)
                .param("credit", maxOf(-entry.debit, Money.ZERO).paise)
                .update()
        }
        return true
    }

    /** Whether a movement of [kind] for [referenceId] was booked. */
    fun isBooked(
        kind: String,
        referenceId: UUID,
    ): Boolean =
        jdbc
            .sql("SELECT EXISTS (SELECT 1 FROM ledger_transactions WHERE kind = :kind AND reference_id = :reference)")
            .param("kind", kind)
            .param("reference", referenceId)
            .query(Boolean::class.java)
            .single()

    /** What is left of the customer's payment for an undelivered order. */
    fun depositHeld(orderId: OrderId): Money =
        Money(
            jdbc
                .sql(
                    """
                    SELECT COALESCE(sum(e.credit_paise - e.debit_paise), 0) FROM ledger_entries e
                    JOIN ledger_transactions t ON t.id = e.transaction_id
                    WHERE t.order_id = :orderId AND e.account = 'CUSTOMER_DEPOSITS'
                    """.trimIndent(),
                ).param("orderId", orderId.value)
                .query(Long::class.java)
                .single(),
        )

    /** The brand's balance, in its favour, from everything dated before [date]. */
    fun brandBalanceBefore(
        brandId: BrandId,
        date: LocalDate,
    ): Money =
        Money(
            jdbc
                .sql(
                    """
                    SELECT COALESCE(sum(e.credit_paise - e.debit_paise), 0) FROM ledger_entries e
                    JOIN ledger_transactions t ON t.id = e.transaction_id
                    WHERE t.brand_id = :brandId AND e.account = 'BRAND_BALANCE' AND t.accounting_date < :date
                    """.trimIndent(),
                ).param("brandId", brandId.value)
                .param("date", date)
                .query(Long::class.java)
                .single(),
        )

    /** The brand's statement lines from [from] to [to] (both included), in its favour, without the settlement. */
    fun brandLines(
        brandId: BrandId,
        from: LocalDate,
        to: LocalDate,
    ): Map<StatementLine, Money> =
        jdbc
            .sql(
                """
                SELECT e.line, sum(e.credit_paise - e.debit_paise) AS amount FROM ledger_entries e
                JOIN ledger_transactions t ON t.id = e.transaction_id
                WHERE t.brand_id = :brandId AND e.account = 'BRAND_BALANCE' AND e.line <> 'SETTLEMENT'
                  AND t.accounting_date BETWEEN :from AND :to
                GROUP BY e.line HAVING sum(e.credit_paise - e.debit_paise) <> 0
                """.trimIndent(),
            ).param("brandId", brandId.value)
            .param("from", from)
            .param("to", to)
            .query { rs, _ -> StatementLine.valueOf(rs.getString("line")) to Money(rs.getLong("amount")) }
            .list()
            .toMap()

    /** The orders behind a statement: every movement tied to an order from [from] to [to], oldest first. */
    fun brandOrders(
        brandId: BrandId,
        from: LocalDate,
        to: LocalDate,
    ): List<StatementOrderRow> =
        jdbc
            .sql(
                """
                SELECT t.order_id, t.kind, t.note, t.accounting_date, e.line, e.credit_paise - e.debit_paise AS amount
                FROM ledger_entries e JOIN ledger_transactions t ON t.id = e.transaction_id
                WHERE t.brand_id = :brandId AND t.order_id IS NOT NULL AND e.account = 'BRAND_BALANCE'
                  AND t.accounting_date BETWEEN :from AND :to
                ORDER BY t.accounting_date, t.created_at, t.id
                """.trimIndent(),
            ).param("brandId", brandId.value)
            .param("from", from)
            .param("to", to)
            .query { rs, _ ->
                StatementOrderRow(
                    OrderId(rs.getObject("order_id", UUID::class.java)),
                    rs.getString("note"),
                    rs.getObject("accounting_date", LocalDate::class.java),
                    mapOf(StatementLine.valueOf(rs.getString("line")) to Money(rs.getLong("amount"))),
                )
            }.list()
            .groupBy { Triple(it.orderId, it.note, it.date) }
            .map { (key, rows) ->
                val lines = rows.flatMap { it.lines.entries }.groupBy({ it.key }, { it.value })
                StatementOrderRow(key.first, key.second, key.third, lines.mapValues { (_, v) -> v.reduce(Money::plus) })
            }

    /** How many orders were billed from [from] to [to] (both included). */
    fun ordersBilled(
        brandId: BrandId,
        from: LocalDate,
        to: LocalDate,
    ): Int =
        jdbc
            .sql(
                "SELECT count(*) FROM ledger_transactions " +
                    "WHERE brand_id = :brandId AND kind = 'ORDER_FEES' AND accounting_date BETWEEN :from AND :to",
            ).param("brandId", brandId.value)
            .param("from", from)
            .param("to", to)
            .query(Int::class.java)
            .single()

    /** Every account's balance in [cityId], debits positive. PAY-01: they always sum to zero. */
    fun balances(cityId: CityId): Map<Account, Money> =
        jdbc
            .sql("SELECT account, sum(debit_paise - credit_paise) AS balance FROM ledger_entries WHERE city_id = :cityId GROUP BY account")
            .param("cityId", cityId.value)
            .query { rs, _ -> Account.valueOf(rs.getString("account")) to Money(rs.getLong("balance")) }
            .list()
            .toMap()
}
