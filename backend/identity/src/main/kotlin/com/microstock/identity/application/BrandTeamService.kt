// Brand team members: the first admin at sign-up, and teammates invited by a brand admin.
// Module: identity (module 1). Rules: IDN-03 (a brand user acts only within their own brand).

package com.microstock.identity.application

import com.microstock.identity.api.BrandUserAdded
import com.microstock.identity.api.IDENTITY_MODULE
import com.microstock.identity.domain.PhoneNumber
import com.microstock.identity.infrastructure.BrandUserRow
import com.microstock.identity.infrastructure.JdbcBrandUsers
import com.microstock.identity.infrastructure.JdbcUsers
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** A brand team member as the brand portal shows it. */
data class BrandUserView(
    val id: UUID,
    val brandId: BrandId,
    val displayName: String,
    val phone: String,
    val email: String?,
    val brandRole: String,
    val status: String,
)

/** Who to invite to the brand portal. */
data class BrandInvite(
    val phone: String,
    val displayName: String,
    val email: String?,
)

/** Brand team use cases. */
@Service
class BrandTeamService(
    private val brandUsers: JdbcBrandUsers,
    private val users: JdbcUsers,
    private val outbox: EventOutbox,
) {
    /**
     * Adds the first admin of a new brand (called by catalogue at sign-up). Publishes `BrandUserAdded`.
     *
     * @throws DomainException with CONFLICT if the user already belongs to a brand
     */
    @Transactional
    fun addFirstAdmin(
        brandId: BrandId,
        cityId: CityId,
        userId: UserId,
        displayName: String,
        email: String?,
    ) {
        val user = users.find(userId) ?: throw NotFoundException("User", userId)
        if (brandUsers.findLiveByPhone(user.phone) != null) {
            throw DomainException(ErrorCode.CONFLICT, "This phone number already belongs to a brand.")
        }
        val row = BrandUserRow(UUID.randomUUID(), cityId, brandId, userId, user.phone, displayName, email, "ADMIN", "ACTIVE")
        brandUsers.insert(row, invitedBy = "self-signup")
        users.nameIfMissing(userId, displayName)
        outbox.append(IDENTITY_MODULE, BrandUserAdded(brandId, row.id, userId, row.brandRole, cityId))
    }

    /**
     * Invites a teammate to the caller's brand. They sign in with an OTP on the invited phone.
     *
     * IDN-03: the brand comes from the caller's token, never from the request, and only that brand's
     * admins may invite.
     *
     * @throws DomainException with FORBIDDEN if the caller is not an admin of a brand
     * @throws DomainException with CONFLICT if the phone already belongs to a brand
     */
    @Transactional
    fun invite(
        caller: AuthenticatedUser,
        invite: BrandInvite,
    ): BrandUserView {
        val brandId = requireBrandAdmin(caller)
        val phone = PhoneNumber.parse(invite.phone)
        if (brandUsers.findLiveByPhone(phone) != null) {
            throw DomainException(ErrorCode.CONFLICT, "This phone number already belongs to a brand.")
        }
        val admin = requireNotNull(brandUsers.listForBrand(brandId).first { it.userId == caller.userId })
        val row =
            BrandUserRow(
                UUID.randomUUID(),
                admin.cityId,
                brandId,
                null,
                phone,
                invite.displayName.trim(),
                invite.email?.trim(),
                "MEMBER",
                "INVITED",
            )
        brandUsers.insert(row, invitedBy = caller.auditLabel())
        outbox.append(IDENTITY_MODULE, BrandUserAdded(brandId, row.id, null, row.brandRole, admin.cityId))
        return view(row)
    }

    /** The caller's brand team (IDN-03: own brand only). @throws DomainException with FORBIDDEN without a brand */
    @Transactional(readOnly = true)
    fun team(caller: AuthenticatedUser): List<BrandUserView> {
        val brandId = caller.brandId?.takeIf { Role.BRAND_USER in caller.roles } ?: throw noBrand()
        return brandUsers.listForBrand(brandId).map(::view)
    }

    private fun requireBrandAdmin(caller: AuthenticatedUser): BrandId {
        val brandId = caller.brandId?.takeIf { Role.BRAND_USER in caller.roles } ?: throw noBrand()
        val isAdmin =
            brandUsers
                .listForBrand(
                    brandId,
                ).any { it.userId == caller.userId && it.brandRole == "ADMIN" && it.status == "ACTIVE" }
        if (!isAdmin) throw DomainException(ErrorCode.FORBIDDEN, "Only a brand admin can invite teammates.")
        return brandId
    }

    private fun noBrand() = DomainException(ErrorCode.FORBIDDEN, "Sign in as a member of a brand to manage its team.")

    private fun view(row: BrandUserRow) =
        BrandUserView(row.id, row.brandId, row.displayName, row.phone.value, row.email, row.brandRole, row.status)
}
