// Spring wiring for the payments module (module 7): migrations, the gateway and public endpoints.

package com.microstock.payments

import com.microstock.payments.application.DemoPaymentGateway
import com.microstock.payments.application.PaymentGateway
import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers payments' migrations, gateway and signed-out endpoints. */
@Configuration
class PaymentsModuleConfiguration {
    /** Payments' own tables. */
    @Bean
    fun paymentsMigrations() = ModuleMigrations(module = "payments", order = 45)

    /**
     * The gateway named by `microstock.payments.gateway`. Only `demo` exists so far.
     * TODO(step 4 follow-up): `razorpay` with test keys from the environment.
     */
    @Bean
    fun paymentGateway(
        @Value("\${microstock.payments.gateway:demo}") name: String,
    ): PaymentGateway =
        when (name.lowercase()) {
            "demo" -> DemoPaymentGateway()
            else -> error("Unknown payment gateway '$name'")
        }

    /** The demo UPI sheet completes payments without signing in (the payment ID is unguessable). */
    @Bean
    fun paymentsPublicEndpoints() = PublicEndpoints(module = "payments", paths = listOf("/api/v1/payments/*/demo-capture"))
}
