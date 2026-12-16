// Local-only endpoint that mints tokens for any role, so developers and app shells can call the API
// before identity (module 1) exists. Module: app. Never enabled outside the `local` profile.

package com.microstock.app.security

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.IssuedToken
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.auth.TokenIssuer
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import io.swagger.v3.oas.annotations.Hidden
import jakarta.validation.constraints.NotEmpty
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Body of `POST /dev/tokens`.
 *
 * @property roles role claim values, e.g. `["admin"]`
 */
data class DevTokenRequest(
    @field:NotEmpty val roles: List<String>,
    val userId: UUID? = null,
    val cityId: UUID? = null,
    val brandId: UUID? = null,
    val stockistId: UUID? = null,
)

/** Issues a token for whatever roles are asked for. Exists only when the dev flag is on. */
@Hidden
@RestController
@ConditionalOnProperty(name = ["microstock.dev.token-endpoint-enabled"], havingValue = "true")
class DevTokenController(
    private val tokens: TokenIssuer,
) {
    /**
     * Mints a token. Unknown role names are refused.
     *
     * @throws IllegalArgumentException for an unknown role
     */
    @PostMapping("/dev/tokens")
    fun issue(
        @Validated @RequestBody request: DevTokenRequest,
    ): IssuedToken {
        val roles = request.roles.map { requireNotNull(Role.fromClaim(it)) { "Unknown role '$it'" } }.toSet()
        return tokens.issue(
            AuthenticatedUser(
                userId = UserId(request.userId ?: UUID.randomUUID()),
                roles = roles,
                cityId = request.cityId?.let(::CityId),
                brandId = request.brandId?.let(::BrandId),
                stockistId = request.stockistId?.let(::StockistId),
            ),
        )
    }
}
