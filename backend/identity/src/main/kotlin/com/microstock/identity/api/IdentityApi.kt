// Public interface of the identity module (module 1). Other modules call identity only through
// this file and the types next to it. Rules: IDN-02 (only approved stockists get stock or orders).

package com.microstock.identity.api

import com.microstock.shared.api.geo.GeoPoint
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.ids.UserId

/** What other modules may ask identity. */
interface IdentityApi {
    /** A stockist's public facts, or null if there is no such stockist. */
    fun stockist(id: StockistId): StockistSummary?

    /**
     * IDN-02: true only when every verification check is approved and the stockist is active
     * (`APPROVED`, not suspended). Inventory and dispatch must ask this before assigning stock or orders.
     */
    fun isStockistAssignable(id: StockistId): Boolean

    /**
     * IDN-02: every stockist in [cityId] that may hold stock right now (approved, all five checks
     * approved, not suspended), by name. Inventory uses it to suggest an inbound split and to group
     * stock by area.
     */
    fun assignableStockists(cityId: CityId): List<StockistSummary>

    /**
     * The verified phone number (E.164, e.g. `+919810000001`) of a phone-OTP user, or null. Orders
     * uses it to keep a brand's customer record (ORD-06); it never leaves the brand's own data.
     */
    fun phoneOf(userId: UserId): String?

    /**
     * Makes [userId] the first admin of a newly created brand, so they can manage it in the brand
     * portal. Called by catalogue inside its brand sign-up transaction; publishes `BrandUserAdded`.
     *
     * @throws com.microstock.shared.api.errors.DomainException with CONFLICT if the user already belongs to a brand
     */
    fun addBrandAdmin(
        brandId: BrandId,
        cityId: CityId,
        userId: UserId,
        displayName: String,
        email: String?,
    )
}

/** Stockist status. `APPLIED` until all five checks pass and ops approve (IDN-02). */
enum class StockistStatus { APPLIED, APPROVED, SUSPENDED, REJECTED }

/**
 * A stockist as other modules see it: no documents, no personal details beyond the name.
 *
 * @property location the stockist's home on the map; dispatch uses it for distance (DSP-01) and as the
 *   pickup point of trips. Never shown to brands or customers.
 */
data class StockistSummary(
    val id: StockistId,
    val cityId: CityId,
    val areaId: AreaId,
    val displayName: String,
    val status: StockistStatus,
    val location: GeoPoint,
)

/**
 * The five verification checks of IDN-02. Each needs an approved document before a stockist may
 * hold stock or pack orders.
 *
 * @property label plain-English name shown in the apps
 */
enum class StockistCheck(
    val label: String,
) {
    ID_PROOF("ID proof"),
    ADDRESS_PROOF("Address proof"),
    POLICE_VERIFICATION("Police verification"),
    SOCIETY_NOC("Society NOC"),
    FSSAI_REGISTRATION("FSSAI registration"),
}
