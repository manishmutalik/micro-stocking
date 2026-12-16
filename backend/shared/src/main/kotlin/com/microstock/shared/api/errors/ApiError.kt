// The one error body every API returns. Module: shared (module 0).

package com.microstock.shared.api.errors

/**
 * The JSON body of every error response, across all modules.
 *
 * @property code stable machine-readable code, see [ErrorCode]
 * @property message plain-language explanation for people
 * @property details extra facts, for example field errors; empty when there are none
 * @property requestId the request's ID, also sent in the `X-Request-Id` header, for support
 */
data class ApiError(
    val code: String,
    val message: String,
    val details: Map<String, Any?>,
    val requestId: String,
)
