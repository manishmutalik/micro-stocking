// Turns exceptions into the single ApiError format. Module: shared (module 0).
// See docs/decisions/0006-error-model.md.

package com.microstock.shared.web

import com.microstock.shared.api.errors.ApiError
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authorization.AuthorizationDeniedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.resource.NoResourceFoundException

/** Builds [ApiError] bodies with the current request ID. */
object ApiErrors {
    /** An error body for [code] with the current request ID. */
    fun body(
        code: ErrorCode,
        message: String,
        details: Map<String, Any?> = emptyMap(),
    ) = ApiError(code.code, message, details, RequestIds.current() ?: "none")

    /** A response entity with the right HTTP status. */
    fun response(
        code: ErrorCode,
        message: String,
        details: Map<String, Any?> = emptyMap(),
    ): ResponseEntity<ApiError> = ResponseEntity.status(code.httpStatus).body(body(code, message, details))
}

/** Maps every exception reaching a controller to an [ApiError] with the right status. */
@RestControllerAdvice
class ApiExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Business rule refusals. */
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException) = ApiErrors.response(e.code, e.message ?: e.code.code, e.details)

    /** Bean validation failures on request bodies. */
    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun invalidBody(e: MethodArgumentNotValidException) =
        ApiErrors.response(
            ErrorCode.VALIDATION_FAILED,
            "Some fields are missing or invalid.",
            mapOf("fields" to e.bindingResult.fieldErrors.associate { it.field to (it.defaultMessage ?: "invalid") }),
        )

    /** Malformed JSON, wrong parameter types and missing headers. */
    @ExceptionHandler(
        HttpMessageNotReadableException::class,
        MethodArgumentTypeMismatchException::class,
        MissingRequestHeaderException::class,
    )
    fun badRequest(e: Exception) = ApiErrors.response(ErrorCode.VALIDATION_FAILED, "The request could not be read: ${e.message}")

    /** Method-level security refusals (`@PreAuthorize`). */
    @ExceptionHandler(AccessDeniedException::class, AuthorizationDeniedException::class)
    fun forbidden() = ApiErrors.response(ErrorCode.FORBIDDEN, "You don't have permission to do this.")

    /** Unknown URLs. */
    @ExceptionHandler(NoResourceFoundException::class)
    fun notFound() = ApiErrors.response(ErrorCode.NOT_FOUND, "Not found")

    /** Anything unexpected: logged with the request ID, never leaked to the client. */
    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ApiError> {
        log.error("Unexpected error", e)
        return ResponseEntity
            .status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(ApiErrors.body(ErrorCode.INTERNAL, "Something went wrong. Quote the request ID when contacting support."))
    }
}
