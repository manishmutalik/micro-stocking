// Settings service: cached typed reads of Business settings and audited admin edits.
// Module: shared (module 0). Rules: OPS-01, OPS-02, ORD-05.

package com.microstock.shared.application

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import com.microstock.shared.SharedProperties
import com.microstock.shared.api.audit.AuditCategory
import com.microstock.shared.api.audit.AuditEntry
import com.microstock.shared.api.audit.AuditLog
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.events.DomainEvent
import com.microstock.shared.api.events.EventOutbox
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingNotSetException
import com.microstock.shared.api.settings.SettingType
import com.microstock.shared.api.settings.SettingView
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shared.api.time.TimeWindow
import com.microstock.shared.domain.settings.SettingValueParser
import com.microstock.shared.infrastructure.settings.SettingRow
import com.microstock.shared.infrastructure.settings.SettingsRepository
import com.microstock.shared.web.RequestIds
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/** Published when an admin changes a Business setting. */
data class SettingChanged(
    val key: String,
    override val cityId: CityId?,
    val oldValue: String?,
    val newValue: String?,
    val changedBy: String,
) : DomainEvent {
    override val eventType = "SettingChanged"
    override val aggregateType = "Setting"
    override val aggregateId = key
}

/**
 * Default [SettingsService]. Values are cached per key for `microstock.settings.cache-ttl`
 * and the cache entry is dropped as soon as an edit commits.
 */
@Service
class DefaultSettingsService(
    private val repository: SettingsRepository,
    private val auditLog: AuditLog,
    private val outbox: EventOutbox,
    properties: SharedProperties,
) : SettingsService {
    private val cache: LoadingCache<SettingKey, List<SettingRow>> =
        Caffeine
            .newBuilder()
            .expireAfterWrite(properties.settings.cacheTtl)
            .build { key -> repository.findByKey(key.key) }

    override fun money(
        key: SettingKey,
        cityId: CityId?,
    ): Money = moneyOrNull(key, cityId) ?: throw SettingNotSetException(key)

    override fun moneyOrNull(
        key: SettingKey,
        cityId: CityId?,
    ): Money? {
        SettingValueParser.requireType(key, SettingType.MONEY_PAISE)
        return raw(key, cityId)?.let(SettingValueParser::money)
    }

    override fun percent(
        key: SettingKey,
        cityId: CityId?,
    ): BasisPoints = percentOrNull(key, cityId) ?: throw SettingNotSetException(key)

    override fun percentOrNull(
        key: SettingKey,
        cityId: CityId?,
    ): BasisPoints? {
        SettingValueParser.requireType(key, SettingType.PERCENT_BPS)
        return raw(key, cityId)?.let(SettingValueParser::percent)
    }

    override fun choice(
        key: SettingKey,
        cityId: CityId?,
    ): String {
        SettingValueParser.requireType(key, SettingType.CHOICE)
        return raw(key, cityId) ?: throw SettingNotSetException(key)
    }

    override fun number(
        key: SettingKey,
        cityId: CityId?,
    ): Int = numberOrNull(key, cityId) ?: throw SettingNotSetException(key)

    override fun numberOrNull(
        key: SettingKey,
        cityId: CityId?,
    ): Int? {
        SettingValueParser.requireType(key, *WHOLE_NUMBER_TYPES)
        return raw(key, cityId)?.let(SettingValueParser::number)
    }

    override fun timeWindow(
        key: SettingKey,
        cityId: CityId?,
    ): TimeWindow {
        SettingValueParser.requireType(key, SettingType.TIME_WINDOW)
        return SettingValueParser.timeWindow(raw(key, cityId) ?: throw SettingNotSetException(key))
    }

    override fun snapshot(
        keys: Collection<SettingKey>,
        cityId: CityId?,
    ): Map<String, String?> = keys.associate { it.key to raw(it, cityId) }

    override fun list(cityId: CityId?): List<SettingView> {
        val rows = repository.findAll().filter { it.cityId == null || it.cityId == cityId?.value }
        return SettingKey.entries.flatMap { key ->
            val forKey = rows.filter { it.key == key.key }
            if (forKey.isEmpty()) listOf(view(key, null)) else forKey.map { view(key, it) }
        }
    }

    @Transactional
    override fun update(
        key: SettingKey,
        cityId: CityId?,
        value: String?,
        reason: String,
        actor: AuthenticatedUser,
    ): SettingView {
        // OPS-02: only admins change Business settings.
        if (Role.ADMIN !in actor.roles) {
            throw DomainException(ErrorCode.FORBIDDEN, "Only an admin can change Business settings.")
        }
        // OPS-01: every settings change carries a reason.
        if (reason.isBlank()) throw ValidationException("Please give a reason for this change.")
        value?.let { SettingValueParser.validate(key, it) }

        // Lock the row being changed, and record the value that applied before (the city's own
        // value, or the global one it inherited) so the audit trail shows the real change.
        repository.findForUpdate(key.key, cityId?.value)
        val before = effectiveValue(repository.findByKey(key.key), cityId)
        if (value == null && cityId != null) {
            repository.deleteCityOverride(key.key, cityId.value)
        } else {
            repository.upsert(key.key, cityId?.value, value, actor.auditLabel())
        }
        recordChange(key, cityId, before, value, reason, actor)
        evictAfterCommit(key)
        val views = list(cityId).filter { it.key == key.key }
        return views.firstOrNull { it.cityId == cityId } ?: views.first { it.cityId == null }
    }

    private fun recordChange(
        key: SettingKey,
        cityId: CityId?,
        oldValue: String?,
        newValue: String?,
        reason: String,
        actor: AuthenticatedUser,
    ) {
        auditLog.record(
            AuditEntry(
                category = AuditCategory.SETTINGS,
                action = "setting.updated",
                entityType = "Setting",
                entityId = key.key,
                actor = actor.auditLabel(),
                cityId = cityId,
                reason = reason,
                before = mapOf("value" to oldValue),
                after = mapOf("value" to newValue),
                requestId = RequestIds.current(),
            ),
        )
        outbox.append(MODULE, SettingChanged(key.key, cityId, oldValue, newValue, actor.auditLabel()))
    }

    // The city's own value wins over the global value; null when neither is set.
    private fun raw(
        key: SettingKey,
        cityId: CityId?,
    ): String? = effectiveValue(cache.get(key), cityId)

    private fun effectiveValue(
        rows: List<SettingRow>,
        cityId: CityId?,
    ): String? {
        val cityRow = cityId?.let { id -> rows.firstOrNull { it.cityId == id.value } }
        return cityRow?.value ?: rows.firstOrNull { it.cityId == null }?.value
    }

    private fun view(
        key: SettingKey,
        row: SettingRow?,
    ) = SettingView(
        key = key.key,
        type = key.type,
        cityId = row?.cityId?.let(::CityId),
        value = row?.value,
        usedBy = key.usedBy,
        openDecision = key.openDecision?.takeIf { row?.value == null },
        updatedAt = row?.updatedAt,
        updatedBy = row?.updatedBy,
        choices = key.choices,
    )

    private fun evictAfterCommit(key: SettingKey) {
        cache.invalidate(key)
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = cache.invalidate(key)
                },
            )
        }
    }

    private companion object {
        const val MODULE = "shared"
        val WHOLE_NUMBER_TYPES = arrayOf(SettingType.COUNT, SettingType.MONTHS, SettingType.DAYS, SettingType.MINUTES)
    }
}
