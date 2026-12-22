// Implementation of the identity module's public interface (IdentityApi) for other modules.
// Module: identity (module 1). Rules: IDN-02.

package com.microstock.identity.application

import com.microstock.identity.api.BrandTeamContact
import com.microstock.identity.api.IdentityApi
import com.microstock.identity.api.StaffContact
import com.microstock.identity.api.StockistContact
import com.microstock.identity.api.StockistPayee
import com.microstock.identity.api.StockistStatus
import com.microstock.identity.api.StockistSummary
import com.microstock.identity.domain.StockistVerification
import com.microstock.identity.infrastructure.JdbcBrandUsers
import com.microstock.identity.infrastructure.JdbcStaffUsers
import com.microstock.identity.infrastructure.JdbcStockists
import com.microstock.identity.infrastructure.JdbcUsers
import com.microstock.identity.infrastructure.StockistRow
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Answers other modules' questions about people and stockists. */
@Service
class IdentityFacade(
    private val stockists: JdbcStockists,
    private val brandTeam: BrandTeamService,
    private val users: JdbcUsers,
    private val brandUsers: JdbcBrandUsers,
    private val staff: JdbcStaffUsers,
) : IdentityApi {
    @Transactional(readOnly = true)
    override fun phoneOf(userId: UserId): String? = users.find(userId)?.phone?.value

    override fun stockist(id: StockistId): StockistSummary? =
        stockists.find(id)?.let { StockistSummary(it.id, it.cityId, it.areaId, it.displayName, it.status, it.location) }

    // IDN-02: both the status and the five checks are verified, so even a status set by hand in the
    // database can't make a stockist with an unapproved check assignable.
    @Transactional(readOnly = true)
    override fun isStockistAssignable(id: StockistId): Boolean {
        val row = stockists.find(id) ?: return false
        if (row.status != StockistStatus.APPROVED) return false
        return StockistVerification(stockists.documents(id).associate { it.check to it.status }).canApprove
    }

    @Transactional(readOnly = true)
    override fun assignableStockists(cityId: CityId): List<StockistSummary> =
        stockists
            .listByStatus(listOf(StockistStatus.APPROVED))
            .filter { it.cityId == cityId && isStockistAssignable(it.id) }
            .map { StockistSummary(it.id, it.cityId, it.areaId, it.displayName, it.status, it.location) }
            .sortedBy { it.displayName }

    @Transactional(readOnly = true)
    override fun payableStockists(cityId: CityId): List<StockistPayee> =
        stockists
            .listByStatus(PAID_STATUSES)
            .filter { it.cityId == cityId }
            .map(::payee)
            .sortedBy { it.displayName }

    override fun stockistPayee(id: StockistId): StockistPayee? = stockists.find(id)?.takeIf { it.status in PAID_STATUSES }?.let(::payee)

    private fun payee(it: StockistRow) = StockistPayee(it.id, it.cityId, it.displayName, it.status, it.approvedAt ?: it.appliedAt)

    @Transactional(readOnly = true)
    override fun stockistContact(id: StockistId): StockistContact? =
        stockists.find(id)?.let { StockistContact(it.id, it.cityId, it.displayName, it.phone.value, it.preferredLanguage) }

    // IDN-03: listForBrand only ever reads the one brand's rows.
    @Transactional(readOnly = true)
    override fun brandTeamContacts(brandId: BrandId): List<BrandTeamContact> =
        brandUsers
            .listForBrand(brandId)
            .filter { it.status == "ACTIVE" }
            .map { BrandTeamContact(it.id, it.userId, it.displayName, it.phone.value, it.email, it.brandRole) }

    @Transactional(readOnly = true)
    override fun opsStaffContacts(cityId: CityId?): List<StaffContact> =
        staff.activeOps(cityId).map { StaffContact(it.id, it.displayName, it.email) }

    override fun addBrandAdmin(
        brandId: BrandId,
        cityId: CityId,
        userId: UserId,
        displayName: String,
        email: String?,
    ) = brandTeam.addFirstAdmin(brandId, cityId, userId, displayName, email)

    private companion object {
        val PAID_STATUSES = listOf(StockistStatus.APPROVED, StockistStatus.SUSPENDED)
    }
}
