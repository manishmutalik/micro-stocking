// Sends sign-in codes through the notifications module's SMS (build step 6), and logs each request.
// Module: identity (module 1). Rules: IDN-01, NTF-04 (a failed provider never blocks sign-in).

package com.microstock.identity.infrastructure

import com.microstock.identity.IdentityProperties
import com.microstock.identity.api.OtpMessenger
import com.microstock.identity.application.OtpSender
import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/**
 * Hands the code to the [OtpMessenger] (the notifications module) when there is one, and logs that a
 * code was sent with the phone masked. The code itself is logged only when
 * `microstock.identity.otp.dev-echo` is on (local development), never in real environments.
 */
@Component
class LoggingOtpSender(
    private val properties: IdentityProperties,
    private val messenger: ObjectProvider<OtpMessenger>,
) : OtpSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        phone: PhoneNumber,
        code: String,
        purpose: OtpPurpose,
    ) {
        if (properties.otp.devEcho) log.info("OTP for {} ({}): {} [dev echo]", phone.masked(), purpose, code)
        val sender = messenger.ifAvailable
        if (sender == null) {
            log.warn("OTP requested for {} ({}) but no SMS sender is configured", phone.masked(), purpose)
            return
        }
        sender.sendOtp(phone.value, code, purpose.name)
    }
}
