// HTTP security for the whole backend: stateless JWT auth, the five roles, and error bodies in the
// shared ApiError format. Module: app. Rules: IDN-03 (scoped access), OPS-02 (admin above ops).

package com.microstock.app.security

import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.web.PublicEndpoints
import com.microstock.shared.infrastructure.auth.JwtTokenService
import com.microstock.shared.web.ApiErrors
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.convert.converter.Converter
import org.springframework.http.MediaType
import org.springframework.security.access.hierarchicalroles.RoleHierarchy
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.security.web.SecurityFilterChain
import tools.jackson.databind.ObjectMapper

/**
 * Configures Spring Security. Public paths are [PUBLIC_PATHS] plus each module's [PublicEndpoints];
 * everything else needs a token.
 */
@Configuration
@EnableMethodSecurity
class SecurityConfiguration(
    private val objectMapper: ObjectMapper,
    private val modulePublicEndpoints: List<PublicEndpoints>,
) {
    /** The filter chain: no sessions, no CSRF (no cookies are used), JWT bearer tokens. */
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        jwtDecoder: JwtDecoder,
    ): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it.requestMatchers(*PUBLIC_PATHS).permitAll()
                // Each module declares its own public endpoints (sign-in, public Storefront pages).
                modulePublicEndpoints.flatMap { e -> e.paths }.forEach { path -> it.requestMatchers(path).permitAll() }
                it.anyRequest().authenticated()
            }.oauth2ResourceServer { rs ->
                rs.jwt { jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(RolesClaimConverter()) }
                rs.authenticationEntryPoint { _, response, _ -> unauthenticated(response) }
                rs.accessDeniedHandler { _, response, _ -> forbidden(response) }
            }.exceptionHandling {
                it.authenticationEntryPoint { _, response, _ -> unauthenticated(response) }
                it.accessDeniedHandler { _, response, _ -> forbidden(response) }
            }
        return http.build()
    }

    /** Verifies token signature, expiry and issuer. */
    @Bean
    fun jwtDecoder(tokens: JwtTokenService): JwtDecoder = tokens.decoder()

    /** OPS-02: an admin can do everything ops can do. */
    @Bean
    fun roleHierarchy(): RoleHierarchy =
        RoleHierarchyImpl
            .withDefaultRolePrefix()
            .role(Role.ADMIN.name)
            .implies(Role.OPS.name)
            .build()

    private fun unauthenticated(response: HttpServletResponse) =
        writeError(response, ErrorCode.UNAUTHENTICATED, "Please sign in to continue.")

    private fun forbidden(response: HttpServletResponse) =
        writeError(response, ErrorCode.FORBIDDEN, "You don't have permission to do this.")

    private fun writeError(
        response: HttpServletResponse,
        code: ErrorCode,
        message: String,
    ) {
        response.status = code.httpStatus
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        objectMapper.writeValue(response.outputStream, ApiErrors.body(code, message))
    }

    /** Maps the `roles` claim (e.g. `["brand_user"]`) to authorities (`ROLE_BRAND_USER`). */
    private class RolesClaimConverter : Converter<Jwt, AbstractAuthenticationToken> {
        override fun convert(jwt: Jwt): AbstractAuthenticationToken {
            val authorities =
                jwt
                    .getClaimAsStringList(CurrentUser.Claims.ROLES)
                    .orEmpty()
                    .mapNotNull(Role::fromClaim)
                    .map { SimpleGrantedAuthority(it.authority) }
            return JwtAuthenticationToken(jwt, authorities, jwt.subject.orEmpty())
        }
    }

    companion object {
        /** Paths anyone may call without a token. */
        val PUBLIC_PATHS =
            arrayOf(
                "/api/v1/system/**",
                "/actuator/health/**",
                "/v3/api-docs/**",
                "/swagger-ui/**",
                "/swagger-ui.html",
                "/dev/**", // only mapped when microstock.dev.token-endpoint-enabled=true
                "/error",
            )
    }
}
