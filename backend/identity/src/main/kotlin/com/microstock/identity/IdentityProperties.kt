// Technical configuration of the identity module (not Business settings). Bound from
// `microstock.identity.*`. Module: identity (module 1). Rules: IDN-01, IDN-05.

package com.microstock.identity

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * @property otp how codes are delivered while the notifications module (step 6) is not built
 * @property sso which single sign-on providers staff may use (IDN-05)
 */
@ConfigurationProperties(prefix = "microstock.identity")
data class IdentityProperties(
    val otp: Otp = Otp(),
    val sso: Sso = Sso(),
) {
    /**
     * @property devEcho return the code in the API response; only for local development and tests,
     *   because SMS sending arrives with the notifications module in build step 6
     */
    data class Otp(
        val devEcho: Boolean = false,
    )

    /**
     * @property google Google Workspace sign-in; enabled when a client ID is set
     * @property microsoft Microsoft Entra sign-in; enabled when a client ID and tenant are set
     * @property devEnabled accept `dev:<email>` tokens for staff listed in `staff_users`; local profile only
     */
    data class Sso(
        val google: Google = Google(),
        val microsoft: Microsoft = Microsoft(),
        val devEnabled: Boolean = false,
    )

    /**
     * @property clientId OAuth client ID the ID token must be issued for (`aud`)
     * @property hostedDomains Workspace domains allowed to sign in (`hd` claim); empty means any listed staff email
     */
    data class Google(
        val clientId: String = "",
        val hostedDomains: List<String> = emptyList(),
    )

    /**
     * @property clientId application (client) ID registered in Entra (`aud`)
     * @property tenantId the organisation's tenant ID; tokens from other tenants are refused
     */
    data class Microsoft(
        val clientId: String = "",
        val tenantId: String = "",
    )
}
