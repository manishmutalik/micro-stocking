// Public interface of the settings service: typed reads of Business settings, and audited edits.
// Module: shared (module 0). Rules: OPS-01 (edits need a reason, audited), OPS-02 (admin only),
// ORD-05 (orders snapshot the values they were priced with).

package com.microstock.shared.api.settings

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.time.TimeWindow
import java.time.Instant

/**
 * Reads Business settings from the `settings` table, with a short-lived cache.
 *
 * Every read takes an optional city: a value stored for that city wins over the global value.
 * Reads of a setting that has no value throw [SettingNotSetException], except the `OrNull`
 * variants, which are for settings under an open decision (the caller switches the feature off).
 */
interface SettingsService {
    /** Reads a money setting. @throws SettingNotSetException if it has no value. */
    fun money(
        key: SettingKey,
        cityId: CityId? = null,
    ): Money

    /** Reads a money setting that may be unset (open decision); null means "feature off". */
    fun moneyOrNull(
        key: SettingKey,
        cityId: CityId? = null,
    ): Money?

    /** Reads a percentage setting. @throws SettingNotSetException if it has no value. */
    fun percent(
        key: SettingKey,
        cityId: CityId? = null,
    ): BasisPoints

    /** Reads a percentage setting that may be unset (open decision); null means "feature off". */
    fun percentOrNull(
        key: SettingKey,
        cityId: CityId? = null,
    ): BasisPoints?

    /** Reads a [SettingType.CHOICE] setting: one of [SettingKey.choices]. @throws SettingNotSetException if unset. */
    fun choice(
        key: SettingKey,
        cityId: CityId? = null,
    ): String

    /** Reads a whole-number setting (counts, months, days, minutes). @throws SettingNotSetException if unset. */
    fun number(
        key: SettingKey,
        cityId: CityId? = null,
    ): Int

    /** Reads a whole-number setting that may be unset (open decision). */
    fun numberOrNull(
        key: SettingKey,
        cityId: CityId? = null,
    ): Int?

    /** Reads a daily time window setting. @throws SettingNotSetException if it has no value. */
    fun timeWindow(
        key: SettingKey,
        cityId: CityId? = null,
    ): TimeWindow

    /**
     * Captures the current raw values of [keys] for a city, for storing on an order (ORD-05) so a
     * later change never reprices it. Unset keys map to null.
     */
    fun snapshot(
        keys: Collection<SettingKey>,
        cityId: CityId?,
    ): Map<String, String?>

    /** Lists every setting with its global value and, when [cityId] is given, the city's override. */
    fun list(cityId: CityId? = null): List<SettingView>

    /**
     * Changes a setting. OPS-02: only admins; OPS-01: a reason is required and the change is
     * written to the audit log with the old and new value. A `SettingChanged` event is published.
     *
     * @param value the new raw value, or null to unset (a city override is then removed)
     * @throws com.microstock.shared.api.errors.ValidationException if the value doesn't parse or reason is blank
     * @throws com.microstock.shared.api.errors.DomainException with FORBIDDEN if [actor] is not an admin
     */
    fun update(
        key: SettingKey,
        cityId: CityId?,
        value: String?,
        reason: String,
        actor: AuthenticatedUser,
    ): SettingView
}

/**
 * One setting as shown in the ops console.
 *
 * @property key the setting key
 * @property type value type
 * @property cityId the city of this value, or null for the global value
 * @property value raw value as stored, null when unset
 * @property choices allowed values of a `CHOICE` setting
 * @property openDecision explanation when the value is awaiting a business decision
 */
data class SettingView(
    val key: String,
    val type: SettingType,
    val cityId: CityId?,
    val value: String?,
    val usedBy: String,
    val openDecision: String?,
    val updatedAt: Instant?,
    val updatedBy: String?,
    val choices: List<String> = emptyList(),
)

/** Thrown when code reads a setting that has no value (for example one awaiting a decision). */
class SettingNotSetException(
    key: SettingKey,
) : com.microstock.shared.api.errors.DomainException(
        com.microstock.shared.api.errors.ErrorCode.SETTING_NOT_SET,
        "Business setting '${key.key}' has no value yet. Ask an admin to set it in the ops console.",
        mapOf("key" to key.key),
    )
