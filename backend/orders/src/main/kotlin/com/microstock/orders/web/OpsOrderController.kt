// Ops actions on orders from the exceptions inbox (design O1). Module: orders (module 4).
// Rules: ORD-02, ORD-07, OPS-01.

package com.microstock.orders.web

import com.microstock.orders.application.OpsOrderResult
import com.microstock.orders.application.OpsOrderService
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.OrderId
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Body of an ops order action: why (OPS-01). */
data class OpsReasonBody(
    val reason: String?,
)

/** Ops order actions. */
@RestController
@RequestMapping("/api/v1/orders")
class OpsOrderController(
    private val ops: OpsOrderService,
) {
    /** Cancels the order and refunds what is left of its payment (ops). */
    @PostMapping("/{orderId}/cancel")
    fun cancel(
        @PathVariable orderId: UUID,
        @RequestBody body: OpsReasonBody,
    ): OpsOrderResult = ops.cancelAndRefund(CurrentUser.require(), OrderId(orderId), body.reason)

    /** ORD-07: refunds the customer's delivery fee (ops). */
    @PostMapping("/{orderId}/refund-delivery-fee")
    fun refundDeliveryFee(
        @PathVariable orderId: UUID,
        @RequestBody body: OpsReasonBody,
    ): OpsOrderResult = ops.refundDeliveryFee(CurrentUser.require(), OrderId(orderId), body.reason)
}
