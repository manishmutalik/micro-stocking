// The key that tells dispatch two orders go to the same door. Module: orders (module 4). Rule: DSP-05.

package com.microstock.orders.domain

import java.security.MessageDigest
import java.util.Locale

/** DSP-05: same address and slot, any brand or channel, one drop. */
object DropKey {
    private const val LENGTH = 24

    /**
     * A hash of the normalised flat and building and the map point rounded to about 11 m, so equal
     * addresses match without dispatch ever seeing the address itself (ORD-06).
     */
    fun of(
        flat: String,
        building: String,
        latitude: Double,
        longitude: Double,
    ): String {
        val text =
            listOf(flat, building).joinToString("|") { it.lowercase().replace(Regex("[^a-z0-9]"), "") } +
                "|%.4f|%.4f".format(Locale.ROOT, latitude, longitude)
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(LENGTH)
    }
}
