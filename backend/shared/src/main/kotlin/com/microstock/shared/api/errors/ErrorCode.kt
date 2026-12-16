// The error codes every API can return, and the HTTP status each maps to.
// Module: shared (module 0). Part of the single error model described in docs/decisions/0006-error-model.md.

package com.microstock.shared.api.errors

/**
 * A stable, machine-readable error code plus the HTTP status it is returned with.
 *
 * Modules define their own codes next to their exceptions, for example
 * `val INSUFFICIENT_STOCK = ErrorCode("INSUFFICIENT_STOCK", 409)`. Codes never change once
 * released because the apps switch on them.
 *
 * @property code upper-case code shown to API clients
 * @property httpStatus HTTP status used when this error reaches a controller
 */
data class ErrorCode(
    val code: String,
    val httpStatus: Int,
) {
    /** Codes shared by every module. */
    companion object {
        val VALIDATION_FAILED = ErrorCode("VALIDATION_FAILED", 400)
        val UNAUTHENTICATED = ErrorCode("UNAUTHENTICATED", 401)
        val FORBIDDEN = ErrorCode("FORBIDDEN", 403)
        val NOT_FOUND = ErrorCode("NOT_FOUND", 404)
        val CONFLICT = ErrorCode("CONFLICT", 409)
        val IDEMPOTENCY_KEY_MISSING = ErrorCode("IDEMPOTENCY_KEY_MISSING", 400)
        val IDEMPOTENCY_KEY_REUSED = ErrorCode("IDEMPOTENCY_KEY_REUSED", 422)
        val IDEMPOTENT_REQUEST_IN_PROGRESS = ErrorCode("IDEMPOTENT_REQUEST_IN_PROGRESS", 409)
        val SETTING_NOT_SET = ErrorCode("SETTING_NOT_SET", 409)
        val INTERNAL = ErrorCode("INTERNAL", 500)
    }
}
