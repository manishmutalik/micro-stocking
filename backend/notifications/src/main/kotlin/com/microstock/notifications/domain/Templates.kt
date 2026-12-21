// Filling in message templates: `{{name}}` placeholders replaced with values. Module: notifications
// (module 8). Rules: NTF-01 (customer templates start with the brand's name), NTF-03 (language fallback).

package com.microstock.notifications.domain

import com.microstock.shared.api.errors.ValidationException

/** Fills `{{name}}` placeholders. */
object TemplateRenderer {
    private val PLACEHOLDER = Regex("""\{\{\s*([A-Za-z][A-Za-z0-9]*)\s*}}""")

    /** The placeholder names used in [text], in order of first use. */
    fun placeholders(text: String): Set<String> = PLACEHOLDER.findAll(text).map { it.groupValues[1] }.toCollection(LinkedHashSet())

    /**
     * Replaces every placeholder in [text] with its value.
     *
     * @throws IllegalArgumentException if a placeholder has no value, so a half-filled message is never sent
     */
    fun render(
        text: String,
        values: Map<String, String>,
    ): String {
        val missing = placeholders(text) - values.keys
        require(missing.isEmpty()) { "No value for ${missing.joinToString()}" }
        return PLACEHOLDER.replace(text) { values.getValue(it.groupValues[1]) }
    }
}

/**
 * A template as stored, for one message, channel (null = any phone channel) and language.
 *
 * @property key the message it is for, e.g. `order_paid.customer`
 */
data class Template(
    val id: java.util.UUID,
    val key: String,
    val channel: Channel?,
    val language: String,
    val subject: String?,
    val body: String,
    val smallPrint: String?,
    val providerTemplateId: String?,
    val active: Boolean,
) {
    /** Who the template is for, from the part of the key after the dot. */
    val audience: Audience get() = audienceOf(key)

    companion object {
        /** `order_paid.customer` → [Audience.CUSTOMER]. */
        fun audienceOf(key: String): Audience = Audience.valueOf(key.substringAfterLast('.').uppercase())
    }
}

/** Template rules checked when ops edit a template. */
object TemplateRules {
    /** NTF-01: the first words of every customer message. */
    const val BRAND_NAME = "{{brandName}}"

    /**
     * Checks an edited template: it may only use the placeholders the message provides ([allowed]), and a
     * customer template must start with the brand's name and must not name the network outside the
     * small print (NTF-01).
     *
     * @throws ValidationException naming what is wrong
     */
    fun checkEdit(
        key: String,
        body: String,
        subject: String?,
        allowed: Set<String>,
        networkName: String,
    ) {
        if (body.isBlank()) throw ValidationException("The message text can't be empty.")
        val unknown = TemplateRenderer.placeholders(body + " " + subject.orEmpty()) - allowed
        if (unknown.isNotEmpty()) {
            throw ValidationException(
                "This message can't fill in ${unknown.joinToString { "{{$it}}" }}. Use only ${allowed.joinToString { "{{$it}}" }}.",
                mapOf("unknown" to unknown.toList()),
            )
        }
        if (Template.audienceOf(key) != Audience.CUSTOMER) return
        // NTF-01: customers hear from the brand; the network appears only in the small print.
        if (!body.trimStart().startsWith(BRAND_NAME)) {
            throw ValidationException("Customer messages must start with $BRAND_NAME (NTF-01).")
        }
        if (body.contains(networkName, ignoreCase = true)) {
            throw ValidationException("Customer messages may name $networkName only in the small print (NTF-01).")
        }
    }
}
