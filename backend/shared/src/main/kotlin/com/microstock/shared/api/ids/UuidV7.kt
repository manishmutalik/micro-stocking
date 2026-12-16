// Generates time-ordered UUIDs (version 7) for every new record.
// Module: shared (module 0). See docs/decisions/0004-typed-ids.md.

package com.microstock.shared.api.ids

import java.security.SecureRandom
import java.time.Clock
import java.util.UUID

/**
 * Creates UUID version 7 values: the first 48 bits are the creation time in milliseconds, so new
 * rows sort by creation time and B-tree indexes stay compact. The rest is random.
 */
object UuidV7 {
    private val random = SecureRandom()
    private const val VERSION_7 = 0x7000L
    private const val VARIANT_RFC_4122 = Long.MIN_VALUE // top bits 10
    private const val TIMESTAMP_SHIFT = 16
    private const val RANDOM_12_BITS = 0x0FFFL
    private const val RANDOM_62_BITS = 0x3FFFFFFFFFFFFFFFL

    /** Returns a new UUIDv7 based on [clock]. */
    fun next(clock: Clock = Clock.systemUTC()): UUID {
        val millis = clock.millis()
        val high = (millis shl TIMESTAMP_SHIFT) or VERSION_7 or (random.nextLong() and RANDOM_12_BITS)
        val low = VARIANT_RFC_4122 or (random.nextLong() and RANDOM_62_BITS)
        return UUID(high, low)
    }
}
