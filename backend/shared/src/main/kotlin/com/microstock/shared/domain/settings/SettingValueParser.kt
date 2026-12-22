// Validates and parses raw setting values by type. Module: shared (module 0).

package com.microstock.shared.domain.settings

import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingType
import com.microstock.shared.api.time.TimeWindow

/** Turns the text stored in the `settings` table into typed values, and checks edits before saving. */
object SettingValueParser {
    /**
     * Checks that [raw] is a valid value for [key].
     *
     * @throws ValidationException with a plain-language message if it isn't
     */
    fun validate(
        key: SettingKey,
        raw: String,
    ) {
        try {
            when (key.type) {
                SettingType.MONEY_PAISE -> require(raw.toLong() >= 0) { "must not be negative" }
                SettingType.PERCENT_BPS -> BasisPoints(raw.toInt())
                SettingType.COUNT, SettingType.MONTHS, SettingType.DAYS, SettingType.MINUTES ->
                    require(raw.toInt() >= 0) { "must not be negative" }
                SettingType.TIME_WINDOW -> TimeWindow.parse(raw)
                SettingType.CHOICE -> require(raw in key.choices) { "choose ${key.choices.joinToString(" or ")}" }
            }
        } catch (e: IllegalArgumentException) {
            throw ValidationException(
                "'$raw' is not a valid value for ${key.key} (${key.type.description}): ${e.message}",
                mapOf("key" to key.key, "type" to key.type.name),
                e,
            )
        } catch (e: java.time.format.DateTimeParseException) {
            throw ValidationException(
                "'$raw' is not a valid time window for ${key.key}. Use HH:mm-HH:mm, for example 18:00-21:00.",
                mapOf("key" to key.key),
                e,
            )
        }
    }

    /** Reads a money value. */
    fun money(raw: String): Money = Money(raw.toLong())

    /** Reads a percentage value. */
    fun percent(raw: String): BasisPoints = BasisPoints(raw.toInt())

    /** Reads a whole-number value. */
    fun number(raw: String): Int = raw.toInt()

    /** Reads a time window value. */
    fun timeWindow(raw: String): TimeWindow = TimeWindow.parse(raw)

    /** Checks the caller asks for a type the key actually has, so a percent is never read as money. */
    fun requireType(
        key: SettingKey,
        vararg allowed: SettingType,
    ) {
        require(key.type in allowed) { "${key.key} is ${key.type}, not ${allowed.joinToString()}" }
    }
}
