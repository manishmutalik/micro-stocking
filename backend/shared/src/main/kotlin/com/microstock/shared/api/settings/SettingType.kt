// The value types a Business setting can have, and how each is written in the settings table.
// Module: shared (module 0).

package com.microstock.shared.api.settings

/** How a setting's value is stored (as text) and read. */
enum class SettingType(
    val description: String,
) {
    /** Rupee amount in integer paise, e.g. `750000` for ₹7,500 (PAY-01). */
    MONEY_PAISE("Amount in paise"),

    /** Percentage in basis points, e.g. `900` for 9%. */
    PERCENT_BPS("Percentage in basis points"),

    /** A whole count, e.g. number of brands. */
    COUNT("Whole number"),

    /** A number of months. */
    MONTHS("Months"),

    /** A number of days. */
    DAYS("Days"),

    /** A number of minutes. */
    MINUTES("Minutes"),

    /** A daily window, e.g. `18:00-21:00`. */
    TIME_WINDOW("Daily time window HH:mm-HH:mm"),

    /** One of the key's fixed [SettingKey.choices], e.g. `ON` or `OFF` for a switch. */
    CHOICE("One of the listed choices"),
}
