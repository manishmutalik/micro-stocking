// Base exception for expected business failures; the web layer turns it into an ApiError.
// Module: shared (module 0).

package com.microstock.shared.api.errors

/**
 * Thrown when a business rule refuses a request. The message is written for people (it may be
 * shown in an app, BRP-04: plain language), the [code] is for programs.
 *
 * @param code the error code and HTTP status
 * @param message one plain sentence saying what went wrong and, where possible, what to do next
 * @param details extra machine-readable facts, for example the SKU that failed
 */
open class DomainException(
    val code: ErrorCode,
    message: String,
    val details: Map<String, Any?> = emptyMap(),
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** The requested record does not exist, or the caller may not know it exists (IDN-03). */
class NotFoundException(
    what: String,
    id: Any,
) : DomainException(ErrorCode.NOT_FOUND, "$what not found", mapOf("id" to id.toString()))

/** The request is well-formed but its values break a rule. */
class ValidationException(
    message: String,
    details: Map<String, Any?> = emptyMap(),
    cause: Throwable? = null,
) : DomainException(ErrorCode.VALIDATION_FAILED, message, details, cause)
