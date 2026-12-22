// Small shared helpers for the inventory use cases: the city's date, shelf-life settings, access
// checks. Module: inventory (module 3). Rules: IDN-02, IDN-03, INV-02, INV-07.

package com.microstock.inventory.application

import com.microstock.catalogue.api.CatalogueApi
import com.microstock.catalogue.api.SkuSummary
import com.microstock.identity.api.IdentityApi
import com.microstock.identity.api.StockistSummary
import com.microstock.inventory.api.InventoryErrors
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** Facts every inventory use case needs. */
@Component
class InventoryContext(
    private val clock: Clock,
    private val cities: CityDirectory,
    private val settings: SettingsService,
    private val identity: IdentityApi,
    private val catalogue: CatalogueApi,
) {
    /** Today's date in the city's time zone (expiry dates are calendar dates). */
    fun today(cityId: CityId): LocalDate = LocalDate.now(clock.withZone(cities.city(cityId)?.timezone ?: clock.zone))

    /** The city's time zone. */
    fun zone(cityId: CityId): ZoneId = cities.city(cityId)?.timezone ?: clock.zone

    /** INV-02: `shelfLife.minMonthsAtReceiving` (Business settings) for the city. */
    fun minMonthsAtInbound(cityId: CityId): Int = settings.number(SettingKey.SHELF_LIFE_MIN_MONTHS_AT_RECEIVING, cityId)

    /** INV-07: `shelfLife.minDaysAtDispatch` (Business settings) for the city. */
    fun minDaysAtDispatch(cityId: CityId): Int = settings.number(SettingKey.SHELF_LIFE_MIN_DAYS_AT_DISPATCH, cityId)

    /** The current time. */
    fun now(): java.time.Instant = clock.instant()

    /** A SKU, or 404. */
    fun sku(id: SkuId): SkuSummary = catalogue.sku(id) ?: throw NotFoundException("SKU", id)

    /** A brand's display name, or empty if unknown. */
    fun brandName(id: com.microstock.shared.api.ids.BrandId): String = catalogue.brand(id)?.displayName ?: ""

    /** A stockist the caller may see (IDN-03), or 404. */
    fun stockistFor(
        caller: AuthenticatedUser,
        id: StockistId,
    ): StockistSummary {
        val stockist = identity.stockist(id)
        if (stockist == null || !caller.canAccessStockist(id)) throw NotFoundException("Stockist", id)
        return stockist
    }

    /** IDN-02: refuses a stockist who may not be given stock. */
    fun requireAssignable(stockist: StockistSummary) {
        if (!identity.isStockistAssignable(stockist.id)) {
            throw DomainException(
                InventoryErrors.STOCKIST_NOT_ASSIGNABLE,
                "${stockist.displayName} can't receive stock yet: every verification check must be approved first.",
                mapOf("stockistId" to stockist.id.toString()),
            )
        }
    }

    /** The stockists who may hold stock in a city (IDN-02). */
    fun assignableStockists(cityId: CityId): List<StockistSummary> = identity.assignableStockists(cityId)

    /** A stockist by ID without an access check (for labels on brand and ops screens). */
    fun stockist(id: StockistId): StockistSummary? = identity.stockist(id)

    /** Refuses callers who are neither in [roles] nor ops. */
    fun requireRole(
        caller: AuthenticatedUser,
        vararg roles: Role,
        message: String,
    ) {
        if (caller.hasRole(Role.OPS) || roles.any { it in caller.roles }) return
        throw DomainException(ErrorCode.FORBIDDEN, message)
    }
}
