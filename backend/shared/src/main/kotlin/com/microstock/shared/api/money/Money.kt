// Money: a rupee amount held as a whole number of paise.
// Module: shared (module 0). Rules: PAY-01 (amounts are integer paise, never floating point).

package com.microstock.shared.api.money

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A rupee amount stored as integer paise (1 rupee = 100 paise).
 *
 * PAY-01: money is never a floating-point number anywhere in the system. Every calculation
 * that can produce a fraction of a paisa (percentages) rounds explicitly, see [percentOf].
 * Negative amounts are allowed so that refunds and ledger reversals can be expressed.
 *
 * In JSON a Money value is written as its paise count, for example `75000` for ₹750.
 *
 * @property paise the amount in paise
 */
@JvmInline
value class Money
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        @get:JsonValue val paise: Long,
    ) : Comparable<Money> {
        /** Adds two amounts. @throws ArithmeticException on overflow. */
        operator fun plus(other: Money): Money = Money(Math.addExact(paise, other.paise))

        /** Subtracts [other] from this amount. @throws ArithmeticException on overflow. */
        operator fun minus(other: Money): Money = Money(Math.subtractExact(paise, other.paise))

        /** Multiplies by a whole quantity, for example a unit price times units ordered. */
        operator fun times(quantity: Int): Money = Money(Math.multiplyExact(paise, quantity.toLong()))

        /** The same amount with the opposite sign, used for ledger reversals (PAY-01). */
        operator fun unaryMinus(): Money = Money(Math.negateExact(paise))

        override fun compareTo(other: Money): Int = paise.compareTo(other.paise)

        /** True when the amount is below zero. */
        val isNegative: Boolean get() = paise < 0

        /** True when the amount is exactly zero. */
        val isZero: Boolean get() = paise == 0L

        /**
         * Applies a percentage, such as a commission rate, and rounds to the nearest paisa.
         *
         * Half a paisa rounds away from zero (HALF_UP), see docs/decisions/0003-money-in-paise.md.
         *
         * @param rate the percentage in basis points (9% = 900)
         * @return the rounded share of this amount
         */
        fun percentOf(rate: BasisPoints): Money {
            val exact = BigDecimal.valueOf(paise) * BigDecimal.valueOf(rate.value.toLong())
            return Money(exact.divide(BASIS_POINTS_PER_WHOLE, 0, RoundingMode.HALF_UP).longValueExact())
        }

        /**
         * Formats the amount the way Indian customers read it: `₹1,25,000` or `₹59.50`.
         * Paise are shown only when they are not zero.
         */
        fun toDisplayString(): String = IndianRupeeFormat.format(this)

        override fun toString(): String = "Money(${toDisplayString()})"

        companion object {
            private val BASIS_POINTS_PER_WHOLE = BigDecimal.valueOf(10_000)

            /** Zero rupees. */
            val ZERO = Money(0)

            /** Creates an amount from whole rupees, for example `Money.ofRupees(59)`. */
            fun ofRupees(rupees: Long): Money = Money(Math.multiplyExact(rupees, PAISE_PER_RUPEE))

            /** Number of paise in one rupee. */
            const val PAISE_PER_RUPEE = 100L
        }
    }

/** Adds up a list of amounts; an empty list sums to [Money.ZERO]. */
fun Iterable<Money>.sum(): Money = fold(Money.ZERO) { total, next -> total + next }
