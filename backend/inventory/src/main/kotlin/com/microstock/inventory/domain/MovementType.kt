// The kinds of stock movement in the ledger. Module: inventory (module 3). Rule: INV-01.

package com.microstock.inventory.domain

/**
 * Why stock moved. Every movement records who, when, why and, for [physical] moves, a photo (INV-01).
 *
 * @property physical true when units physically move in or out of the stockist's home
 */
enum class MovementType(
    val physical: Boolean,
) {
    INBOUND(true),
    RESERVE(false),
    RELEASE(false),
    PICK(true),
    RETURN(true),
    WRITE_OFF(false),
    COUNT_ADJUSTMENT(false),
    TRANSFER_OUT(true),
    TRANSFER_IN(true),
}
