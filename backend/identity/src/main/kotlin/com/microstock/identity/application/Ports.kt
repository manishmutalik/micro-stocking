// Outside services the identity module needs, as interfaces so they can be swapped and faked.
// Module: identity (module 1). Rules: IDN-01 (OTP delivery), IDN-05 (staff single sign-on).

package com.microstock.identity.application

import com.microstock.identity.domain.OtpPurpose
import com.microstock.identity.domain.PhoneNumber

/** Sends an OTP code to a phone. The SMS/WhatsApp implementation arrives with notifications (step 6). */
fun interface OtpSender {
    /** Sends [code] to [phone]; must not block sign-in for long (NTF-04 applies once notifications exist). */
    fun send(
        phone: PhoneNumber,
        code: String,
        purpose: OtpPurpose,
    )
}

/** Single sign-on providers staff may use (IDN-05). `DEV` exists only in the local profile. */
enum class SsoProvider { GOOGLE, MICROSOFT, DEV }

/**
 * A staff identity proven by an SSO provider.
 *
 * @property email the verified work email, matched against `staff_users`
 * @property subject the provider's stable ID for the account
 */
data class VerifiedStaffIdentity(
    val provider: SsoProvider,
    val email: String,
    val subject: String,
)

/** Checks an ID token from Google Workspace or Microsoft Entra. */
fun interface StaffIdentityVerifier {
    /**
     * Verifies [idToken] from [provider].
     *
     * @throws com.microstock.shared.api.errors.DomainException with SSO_REJECTED if the token is invalid,
     *   expired, for another app or tenant, or the provider is not configured
     */
    fun verify(
        provider: SsoProvider,
        idToken: String,
    ): VerifiedStaffIdentity
}
