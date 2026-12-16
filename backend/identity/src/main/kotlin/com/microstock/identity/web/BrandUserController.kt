// Brand team endpoints. Module: identity (module 1). Rules: IDN-03.

package com.microstock.identity.web

import com.microstock.identity.application.BrandInvite
import com.microstock.identity.application.BrandTeamService
import com.microstock.identity.application.BrandUserView
import com.microstock.shared.api.auth.CurrentUser
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Body of `POST /brand-users/invite`. */
data class InviteBody(
    @field:NotBlank(message = "Please enter their mobile number.") val phone: String,
    @field:NotBlank(message = "Please enter their name.") val displayName: String,
    @field:Email(message = "Please enter a valid email address.") val email: String? = null,
)

/** Invite and list brand teammates. The brand always comes from the caller's token (IDN-03). */
@RestController
@RequestMapping("/api/v1/brand-users")
@PreAuthorize("hasRole('BRAND_USER')")
class BrandUserController(
    private val team: BrandTeamService,
) {
    /**
     * A brand admin invites a teammate to the brand portal.
     *
     * @throws com.microstock.shared.api.errors.DomainException FORBIDDEN if the caller is not a brand admin
     */
    @PostMapping("/invite")
    @ResponseStatus(HttpStatus.CREATED)
    fun invite(
        @Valid @RequestBody body: InviteBody,
    ): BrandUserView = team.invite(CurrentUser.require(), BrandInvite(body.phone, body.displayName, body.email))

    /** The caller's brand team. */
    @GetMapping
    fun list(): List<BrandUserView> = team.team(CurrentUser.require())
}
