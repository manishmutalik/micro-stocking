// Request IDs: every request gets one, returned in X-Request-Id and in every error body.
// Module: shared (module 0).

package com.microstock.shared.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/** Access to the current request's ID (also in the logging MDC as `requestId`). */
object RequestIds {
    /** Header carrying the ID in both directions. */
    const val HEADER = "X-Request-Id"
    internal const val MDC_KEY = "requestId"
    private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,64}$")

    /** The current request's ID, or null outside a request. */
    fun current(): String? = MDC.get(MDC_KEY)

    /** Uses the caller's ID if it is safe to log, otherwise makes a new one. */
    internal fun accept(incoming: String?): String = incoming?.takeIf { SAFE_ID.matches(it) } ?: UUID.randomUUID().toString()
}

/** Assigns the request ID before anything else runs, including security. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestIdFilter : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val requestId = RequestIds.accept(request.getHeader(RequestIds.HEADER))
        MDC.put(RequestIds.MDC_KEY, requestId)
        response.setHeader(RequestIds.HEADER, requestId)
        try {
            filterChain.doFilter(request, response)
        } finally {
            MDC.remove(RequestIds.MDC_KEY)
        }
    }
}
