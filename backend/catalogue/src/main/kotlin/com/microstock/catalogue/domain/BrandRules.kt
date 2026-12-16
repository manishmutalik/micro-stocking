// Brand verification, sign-up formats, delivery-fee policy and plan changes.
// Module: catalogue (module 2). Rules: CAT-02, CAT-04, CAT-05.

package com.microstock.catalogue.domain

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.money.Money
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Review state of one brand check. `MISSING` means no document has been uploaded yet. */
enum class CheckStatus { MISSING, PENDING, APPROVED, REJECTED }

/** The three checks of one brand (CAT-02). Checks not in [statuses] count as missing. */
class BrandVerification(
    statuses: Map<BrandCheck, CheckStatus>,
) {
    /** Every check with its state, in display order. */
    val checks: Map<BrandCheck, CheckStatus> = BrandCheck.entries.associateWith { statuses[it] ?: CheckStatus.MISSING }

    /** How many checks are approved, e.g. "2 of 3 checks". */
    val approvedCount: Int get() = checks.values.count { it == CheckStatus.APPROVED }

    /**
     * CAT-02: a brand's products appear on the Storefront only after its GST registration, FSSAI
     * licence and bank account are all approved, so brand approval needs all three.
     */
    val canApprove: Boolean get() = checks.values.all { it == CheckStatus.APPROVED }

    /** Checks still open. */
    val outstanding: List<BrandCheck> get() = checks.filterValues { it != CheckStatus.APPROVED }.keys.toList()
}

/** Format checks for Indian registration numbers entered at sign-up (not business rules). */
object BrandFormats {
    private val GSTIN = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")
    private val FSSAI = Regex("^[0-9]{14}$")
    private val IFSC = Regex("^[A-Z]{4}0[A-Z0-9]{6}$")
    private val ACCOUNT = Regex("^[0-9]{9,18}$")
    private val SLUG = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
    private const val MIN_SLUG = 3
    private const val MAX_SLUG = 40

    /** Upper-cases and checks a GSTIN (15 characters). @throws ValidationException if malformed */
    fun gstin(text: String): String = check(text.trim().uppercase(), GSTIN, "gstin", "GSTIN should be 15 characters, like 27ABCDE1234F1Z5.")

    /** Checks an FSSAI licence number (14 digits). @throws ValidationException if malformed */
    fun fssai(text: String): String = check(text.filter(Char::isDigit), FSSAI, "fssaiLicence", "FSSAI licence number should be 14 digits.")

    /** Upper-cases and checks an IFSC code (11 characters). @throws ValidationException if malformed */
    fun ifsc(text: String): String = check(text.trim().uppercase(), IFSC, "bankIfsc", "IFSC should be 11 characters, like HDFC0001234.")

    /** Checks a bank account number (9 to 18 digits). @throws ValidationException if malformed */
    fun accountNumber(text: String): String =
        check(text.filter(Char::isDigit), ACCOUNT, "bankAccountNumber", "Account number should be 9 to 18 digits.")

    /** A store address such as `millet-mornings`. @throws ValidationException if malformed */
    fun slug(text: String): String {
        val slug = text.trim().lowercase()
        if (slug.length !in MIN_SLUG..MAX_SLUG || !SLUG.matches(slug)) {
            throw ValidationException("Store address can use 3 to 40 lower-case letters, numbers and dashes.", mapOf("field" to "slug"))
        }
        return slug
    }

    /** Turns a brand name into a store address, e.g. "Millet Mornings!" → `millet-mornings`. */
    fun slugFrom(name: String): String =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_SLUG)
            .trim('-')

    private fun check(
        value: String,
        pattern: Regex,
        field: String,
        message: String,
    ): String {
        if (!pattern.matches(value)) throw ValidationException(message, mapOf("field" to field))
        return value
    }
}

/**
 * CAT-04: who pays the delivery fee (`fees.deliveryPerOrder`) on a Storefront order. Exactly one of:
 * the customer pays it, the brand absorbs it, or the brand absorbs it above an order value it sets.
 */
sealed interface DeliveryFeePolicy {
    /** Stored name of the policy. */
    val code: String

    /** The customer pays the full delivery fee. */
    data object PassToCustomer : DeliveryFeePolicy {
        override val code = "PASS_TO_CUSTOMER"
    }

    /** The brand pays the delivery fee on every order. */
    data object Absorb : DeliveryFeePolicy {
        override val code = "ABSORB"
    }

    /** The brand pays the delivery fee when the order value is at or above [threshold]. */
    data class AbsorbAbove(
        val threshold: Money,
    ) : DeliveryFeePolicy {
        override val code = "ABSORB_ABOVE"

        init {
            require(threshold.paise > 0) { "The order value must be more than zero" }
        }
    }

    companion object {
        /**
         * Builds a policy from its stored form.
         *
         * @throws ValidationException if the code is unknown, or the threshold is missing for
         *   `ABSORB_ABOVE` or given for another policy
         */
        fun of(
            code: String,
            thresholdPaise: Long?,
        ): DeliveryFeePolicy =
            when (code) {
                "PASS_TO_CUSTOMER" -> PassToCustomer.also { requireNoThreshold(thresholdPaise) }
                "ABSORB" -> Absorb.also { requireNoThreshold(thresholdPaise) }
                "ABSORB_ABOVE" ->
                    if (thresholdPaise == null || thresholdPaise <= 0) {
                        throw ValidationException(
                            "Please enter the order value above which you pay delivery.",
                            mapOf(
                                "field" to "absorbAbovePaise",
                            ),
                        )
                    } else {
                        AbsorbAbove(Money(thresholdPaise))
                    }
                else -> throw ValidationException("Choose who pays delivery: the customer, you, or you above an order value.")
            }

        private fun requireNoThreshold(thresholdPaise: Long?) {
            if (thresholdPaise !=
                null
            ) {
                throw ValidationException("An order value is only used with 'we pay above'.", mapOf("field" to "absorbAbovePaise"))
            }
        }
    }
}

/** CAT-05: moving between plans. */
object PlanChanges {
    /**
     * The date a plan change takes effect when requested on [today] (in the brand's city time zone):
     * the first day of the next billing month. CAT-05: SKUs, stock and stockists stay as they are.
     */
    fun effectiveFrom(today: LocalDate): LocalDate = today.with(TemporalAdjusters.firstDayOfNextMonth())

    /**
     * Whether a brand on [from] may ask to move to [to]. CAT-05 defines only Storefront → Fulfil;
     * TODO(decision: whether a Fulfil brand may move back to Storefront, and when) until then it is refused.
     */
    fun isAllowed(
        from: BrandPlan,
        to: BrandPlan,
    ): Boolean = from == BrandPlan.STOREFRONT && to == BrandPlan.FULFIL
}
