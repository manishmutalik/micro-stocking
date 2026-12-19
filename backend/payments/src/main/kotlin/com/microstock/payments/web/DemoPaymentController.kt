// The demo gateway's "customer paid" step, for local development and the hosted demo only.
// Module: payments (module 7).

package com.microstock.payments.web

import com.microstock.payments.api.PaymentSummary
import com.microstock.payments.application.PaymentGateway
import com.microstock.payments.application.PaymentService
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.ids.PaymentId
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Body of `POST /payments/{id}/demo-capture`: `UPI` or `CARD`. */
data class DemoCaptureBody(
    val method: String = "UPI",
)

/** Stands in for the gateway's webhook while the demo gateway is configured. */
@RestController
@RequestMapping("/api/v1/payments")
class DemoPaymentController(
    private val payments: PaymentService,
    private val gateway: PaymentGateway,
) {
    /** Completes a demo payment as if the customer paid. 404 unless the demo gateway is in use. */
    @PostMapping("/{id}/demo-capture")
    fun capture(
        @PathVariable id: UUID,
        @RequestBody body: DemoCaptureBody,
    ): PaymentSummary {
        if (gateway.name != "DEMO") throw NotFoundException("Payment", id)
        val method = body.method.uppercase().takeIf { it in setOf("UPI", "CARD") } ?: "UPI"
        return payments.capture(PaymentId(id), method)
    }
}
