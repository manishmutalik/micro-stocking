// Who receives a message and how to reach them: customers (from orders), brand teams and stockists
// (from identity), ops staff (from identity). Module: notifications (module 8). Rules: NTF-02, NTF-03.

package com.microstock.notifications.application

import com.microstock.identity.api.IdentityApi
import com.microstock.notifications.domain.Audience
import com.microstock.notifications.domain.Channel
import com.microstock.notifications.domain.ChannelChoice
import com.microstock.notifications.domain.LanguageRules
import com.microstock.notifications.infrastructure.JdbcPreferences
import com.microstock.orders.api.OrderFacts
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.StockistId
import org.springframework.stereotype.Component

/**
 * One person to message.
 *
 * @property type `CUSTOMER`, `BRAND_USER`, `STOCKIST`, `STAFF` or `PHONE` (stored with the message)
 * @property id their ID in the owning module (the order ID for a customer, ORD-06)
 * @property label how ops see them in the message log
 * @property phone for WhatsApp and SMS
 * @property email for email
 * @property chain the channels to try, in order (NTF-02)
 */
data class Recipient(
    val audience: Audience,
    val type: String,
    val id: String,
    val label: String,
    val phone: String?,
    val email: String?,
    val language: String,
    val chain: List<Channel>,
) {
    /** The address for [channel], or null if this recipient has none. */
    fun addressFor(channel: Channel): String? = if (channel == Channel.EMAIL) email else phone
}

/** Finds recipients through other modules' public APIs. */
@Component
class RecipientDirectory(
    private val identity: IdentityApi,
    private val preferences: JdbcPreferences,
) {
    /** The customer of an order. ORD-06: reached only about this brand's order. */
    fun customer(order: OrderFacts): Recipient =
        Recipient(
            audience = Audience.CUSTOMER,
            type = "CUSTOMER",
            id = order.orderId.toString(),
            label = order.customerName ?: "Customer",
            phone = order.customerPhone,
            email = null,
            language = LanguageRules.languageFor(Audience.CUSTOMER, null, null),
            chain = ChannelChoice().chain(Audience.CUSTOMER),
        )

    /** Everyone active on a brand's team, each with their own channel and language choices. */
    fun brandTeam(brandId: BrandId): List<Recipient> =
        identity.brandTeamContacts(brandId).map { member ->
            val key = (member.userId ?: member.brandUserId).toString()
            val prefs = preferences.find(BRAND_USER, key)
            Recipient(
                audience = Audience.BRAND,
                type = BRAND_USER,
                id = key,
                label = member.displayName,
                phone = member.phone,
                email = member.email,
                language = LanguageRules.languageFor(Audience.BRAND, null, prefs?.language),
                chain = ChannelChoice(prefs?.whatsappEnabled ?: true, prefs?.smsEnabled ?: true).chain(Audience.BRAND),
            )
        }

    /** A stockist, in the language of their profile (NTF-03), or null if unknown. */
    fun stockist(id: StockistId): Recipient? {
        val contact = identity.stockistContact(id) ?: return null
        val prefs = preferences.find(STOCKIST, id.toString())
        return Recipient(
            audience = Audience.STOCKIST,
            type = STOCKIST,
            id = id.toString(),
            label = contact.displayName,
            phone = contact.phone,
            email = null,
            language = LanguageRules.languageFor(Audience.STOCKIST, contact.language, null),
            chain = ChannelChoice(prefs?.whatsappEnabled ?: true, prefs?.smsEnabled ?: true).chain(Audience.STOCKIST),
        )
    }

    /** The ops staff of a city, by email. */
    fun ops(cityId: CityId?): List<Recipient> =
        identity.opsStaffContacts(cityId).map {
            Recipient(
                Audience.OPS,
                "STAFF",
                it.userId.toString(),
                it.displayName,
                null,
                it.email,
                "en",
                ChannelChoice().chain(Audience.OPS),
            )
        }

    /** Display name of a stockist (for ops alerts), or a neutral word. */
    fun stockistName(id: StockistId): String = identity.stockist(id)?.displayName ?: "a stockist"

    private companion object {
        const val BRAND_USER = "BRAND_USER"
        const val STOCKIST = "STOCKIST"
    }
}
