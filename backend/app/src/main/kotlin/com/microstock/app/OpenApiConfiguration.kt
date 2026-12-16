// OpenAPI metadata. The spec is exported to packages/api-client/openapi.json by FoundationsIT and
// the TypeScript client is generated from it. Module: app.

package com.microstock.app

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.servers.Server
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** Describes the API and its bearer-token security for the generated spec. */
@Configuration
class OpenApiConfiguration {
    /** Title, version, a relative server URL (so the spec is identical everywhere) and JWT bearer auth. */
    @Bean
    fun openApi(): OpenAPI =
        OpenAPI()
            .info(Info().title("Micro-Stocking Network API").version("v1"))
            .servers(listOf(Server().url("/")))
            .components(
                Components().addSecuritySchemes(
                    BEARER,
                    SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
                ),
            ).addSecurityItem(SecurityRequirement().addList(BEARER))

    private companion object {
        const val BEARER = "bearer"
    }
}
