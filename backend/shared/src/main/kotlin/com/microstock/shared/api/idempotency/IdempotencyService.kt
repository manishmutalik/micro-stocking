// Makes create-order, payment, carrier and webhook calls safe to retry. Module: shared (module 0).
// See docs/decisions/0007-idempotency.md.

package com.microstock.shared.api.idempotency

/**
 * Runs an action at most once per idempotency key and replays its stored result on retries.
 *
 * - First call with a key: runs the action, stores its result, returns it.
 * - Same key, same request: returns the stored result without running the action again.
 * - Same key, different request: refused with `IDEMPOTENCY_KEY_REUSED`.
 * - Same key while the first call is still running: refused with `IDEMPOTENT_REQUEST_IN_PROGRESS`.
 * - If the action throws, nothing is stored, so the client can retry with the same key.
 */
interface IdempotencyService {
    /**
     * @param scope what the key is for, e.g. `orders.checkout` or `carrier-webhook.porter`
     * @param key the client's idempotency key (header `Idempotency-Key`) or the provider's event ID
     * @param requestFingerprint a hash of the request, see [fingerprint]
     * @param resultType class used to read a stored result back
     * @param action the work to do once
     */
    fun <T : Any> execute(
        scope: String,
        key: String,
        requestFingerprint: String,
        resultType: Class<T>,
        action: () -> T,
    ): T

    companion object {
        /** HTTP header clients send the key in. */
        const val HEADER = "Idempotency-Key"

        /** Longest key accepted. */
        const val MAX_KEY_LENGTH = 200

        /** SHA-256 of the given parts, used as a request fingerprint. */
        fun fingerprint(vararg parts: Any?): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            parts.forEach { digest.update((it?.toString() ?: "\u0000").toByteArray()).also { digest.update(0) } }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
