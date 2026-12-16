// BasisPoints: a percentage held as a whole number of hundredths of a percent.
// Module: shared (module 0). Used for commission and TDS rates read from Business settings.

package com.microstock.shared.api.money

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue

/**
 * A percentage stored as basis points, so rates like 9% or 2.5% never need floating point.
 * 1% = 100 basis points; 100% = 10,000.
 *
 * @property value the rate in basis points; must be between 0 and 10,000
 * @throws IllegalArgumentException if [value] is outside 0..10,000
 */
@JvmInline
value class BasisPoints
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        @get:JsonValue val value: Int,
    ) {
        init {
            require(value in 0..WHOLE) { "A percentage must be between 0% and 100%, got $value basis points" }
        }

        /** The rate as text, for example `9%` or `2.5%`. */
        override fun toString(): String {
            val whole = value / PER_PERCENT
            val fraction = value % PER_PERCENT
            return if (fraction == 0) "$whole%" else "$whole.${fraction.toString().padStart(2, '0').trimEnd('0')}%"
        }

        companion object {
            private const val PER_PERCENT = 100
            private const val WHOLE = 10_000

            /** Creates a rate from whole percent, for example `BasisPoints.ofPercent(9)`. */
            fun ofPercent(percent: Int): BasisPoints = BasisPoints(percent * PER_PERCENT)
        }
    }
