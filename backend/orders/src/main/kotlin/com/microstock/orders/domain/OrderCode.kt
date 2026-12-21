// The short order code people read out: printed on the pack, shown to riders and used in messages.
// Module: orders (module 4).

package com.microstock.orders.domain

import com.microstock.shared.api.ids.OrderId

/** Makes an order's short code. */
object OrderCode {
    private const val LENGTH = 6

    /** The code of [id], e.g. `#4F2A9C`: the last six hex digits of the order ID, upper case. */
    fun of(id: OrderId): String =
        "#" +
            id.value
                .toString()
                .replace("-", "")
                .takeLast(LENGTH)
                .uppercase()
}
