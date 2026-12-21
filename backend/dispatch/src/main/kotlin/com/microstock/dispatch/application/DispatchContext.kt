// Facts every dispatch use case needs: time, city time zones, Business settings, stockists.
// Module: dispatch (module 5). Rules: DSP-01, DSP-04, DSP-06, IDN-02, IDN-03.

package com.microstock.dispatch.application

import com.microstock.dispatch.domain.Availability
import com.microstock.dispatch.domain.ScoreWeights
import com.microstock.dispatch.infrastructure.JdbcAvailability
import com.microstock.identity.api.IdentityApi
import com.microstock.identity.api.StockistSummary
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.geo.CityDirectory
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingsService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Shared helpers for the dispatch services. */
@Component
class DispatchContext(
    private val clock: Clock,
    private val cities: CityDirectory,
    private val settings: SettingsService,
    private val identity: IdentityApi,
    private val availability: JdbcAvailability,
) {
    /** The current time. */
    fun now(): Instant = clock.instant()

    /** The city's time zone. */
    fun zone(cityId: CityId): ZoneId = cities.city(cityId)?.timezone ?: clock.zone

    /** Today in the city. */
    fun today(cityId: CityId): LocalDate = LocalDate.now(clock.withZone(zone(cityId)))

    /** When a slot of [date] starting at [start] begins, in the city's time. */
    fun startsAt(
        cityId: CityId,
        date: LocalDate,
        start: LocalTime,
    ): Instant = date.atTime(start).atZone(zone(cityId)).toInstant()

    /**
     * DSP-04: `dispatch.planLeadMinutes` (Business settings). Trips are planned this long before a slot;
     * it is also the pack deadline. If an admin clears the setting, planning falls back to the slot start.
     */
    fun planLead(cityId: CityId): Duration =
        Duration.ofMinutes((settings.numberOrNull(SettingKey.DISPATCH_PLAN_LEAD_MINUTES, cityId) ?: 0).toLong())

    /** DSP-01: the scoring weights `dispatch.weight*Pct` (Business settings). */
    fun weights(cityId: CityId): ScoreWeights =
        ScoreWeights(
            settings.percent(SettingKey.DISPATCH_WEIGHT_DISTANCE_PCT, cityId).value,
            settings.percent(SettingKey.DISPATCH_WEIGHT_FAIR_SHARE_PCT, cityId).value,
            settings.percent(SettingKey.DISPATCH_WEIGHT_RELIABILITY_PCT, cityId).value,
        )

    /** DSP-06: `carrier.maxSharePct` (Business settings), in basis points. */
    fun maxCarrierShareBps(cityId: CityId): Int = settings.percent(SettingKey.CARRIER_MAX_SHARE_PCT, cityId).value

    /** DSP-01: a stockist's availability, or the default (`dispatch.defaultMaxOrdersPerSlot`) if never set. */
    fun availabilityOf(stockist: StockistSummary): Availability =
        availability.find(stockist.id)?.first
            ?: Availability.default(settings.number(SettingKey.DISPATCH_DEFAULT_MAX_ORDERS_PER_SLOT, stockist.cityId))

    /** IDN-02: stockists of a city who may be given orders now. */
    fun assignableStockists(cityId: CityId): List<StockistSummary> = identity.assignableStockists(cityId)

    /** IDN-02: whether a stockist may be given orders now. */
    fun isAssignable(id: StockistId): Boolean = identity.isStockistAssignable(id)

    /** A stockist by ID (labels), or null. */
    fun stockist(id: StockistId): StockistSummary? = identity.stockist(id)

    /** A stockist the caller may act for (IDN-03: the stockist themself, or ops), or 404. */
    fun stockistFor(
        caller: AuthenticatedUser,
        id: StockistId,
    ): StockistSummary {
        val stockist = identity.stockist(id)
        if (stockist == null || !caller.canAccessStockist(id)) throw NotFoundException("Stockist", id)
        return stockist
    }

    /** Refuses callers who are not ops (or admin). */
    fun requireOps(
        caller: AuthenticatedUser,
        message: String,
    ) {
        if (!caller.hasRole(Role.OPS)) throw DomainException(ErrorCode.FORBIDDEN, message)
    }
}
