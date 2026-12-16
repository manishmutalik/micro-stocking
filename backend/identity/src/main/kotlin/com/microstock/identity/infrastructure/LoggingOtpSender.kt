// Stand-in OTP sender until the notifications module (build step 6) sends real SMS/WhatsApp.
// Module: identity (module 1). Rules: IDN-01.

package com.microstock.identity.infrastructure

import com.microstock.identity.IdentityProperties
import com.microstock.identity.application.OtpSender
import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * Logs that a code was sent, with the phone masked. The code itself is logged only when
 * `microstock.identity.otp.dev-echo` is on (local development), never in real environments.
 */
@Component
class LoggingOtpSender(
    private val properties: IdentityProperties,
) : OtpSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(
        phone: PhoneNumber,
        code: String,
        purpose: OtpPurpose,
    ) {
        if (properties.otp.devEcho) {
            log.info("OTP for {} ({}): {} [dev echo]", phone.masked(), purpose, code)
        } else {
            // TODO(step 6): send through the notifications module (SMS with a DLT template, NTF-02).
            log.warn("OTP requested for {} ({}) but no SMS sender is configured yet", phone.masked(), purpose)
        }
    }
}
