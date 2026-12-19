// Runs a request once per `Idempotency-Key`, so the stockist app can retry uploads until they are
// confirmed (STK-01) without receiving or counting twice. Module: inventory (module 3). ADR 0007.

package com.microstock.inventory.web

import com.microstock.shared.api.idempotency.IdempotencyService
import org.springframework.stereotype.Component

/** Wraps an action in [IdempotencyService] when the client sent a key. */
@Component
class Idempotent(
    private val idempotency: IdempotencyService,
) {
    /** Runs [action] once for ([scope], [key]); without a key it just runs it. */
    fun <T : Any> run(
        scope: String,
        key: String?,
        type: Class<T>,
        vararg fingerprint: Any?,
        action: () -> T,
    ): T =
        if (key.isNullOrBlank()) {
            action()
        } else {
            idempotency.execute(scope, key, IdempotencyService.fingerprint(*fingerprint), type, action)
        }
}
