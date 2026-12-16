// Spring wiring for the identity module (module 1): migrations, configuration and public endpoints.

package com.microstock.identity

import com.microstock.identity.application.StaffIdentityVerifier
import com.microstock.identity.infrastructure.OidcStaffIdentityVerifier
import com.microstock.shared.api.modules.ModuleMigrations
import com.microstock.shared.api.web.PublicEndpoints
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Registers the identity module's migrations, properties and sign-in endpoints. */
@Configuration
@EnableConfigurationProperties(IdentityProperties::class)
class IdentityModuleConfiguration {
    /** Identity's own tables. */
    @Bean
    fun identityMigrations() = ModuleMigrations(module = "identity", order = 20)

    /** Sign-in endpoints are reached before anyone has a token. */
    @Bean
    fun identityPublicEndpoints() =
        PublicEndpoints(
            module = "identity",
            paths = listOf("/api/v1/auth/otp/request", "/api/v1/auth/otp/verify", "/api/v1/auth/staff/sso"),
        )

    /** IDN-05: staff identities come only from Google Workspace or Microsoft Entra (dev tokens locally). */
    @Bean
    @ConditionalOnMissingBean
    fun staffIdentityVerifier(properties: IdentityProperties): StaffIdentityVerifier = OidcStaffIdentityVerifier(properties)
}
