// Pure rules of the Shopify integration: shop names, webhook signatures, connection codes, phone numbers and
// the stock figure pushed to Shopify. Module: integration-shopify (module 9). Rules: SHP-01, SHP-04.

package com.microstock.shopify.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A Shopify store's permanent address, e.g. `little-ghee-farm.myshopify.com`. */
object ShopDomain {
    private val PATTERN = Regex("^[a-z0-9][a-z0-9-]*\\.myshopify\\.com$")

    /** The domain in lower case, or null if it isn't a `*.myshopify.com` address. */
    fun normalise(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { PATTERN.matches(it) }
}

/** SHP-01: Shopify signs every webhook (and carrier rate request) with the app's secret. */
object WebhookSignature {
    private const val ALGORITHM = "HmacSHA256"

    /** The base64 HMAC-SHA256 of [body], as Shopify sends it in `X-Shopify-Hmac-Sha256`. */
    fun sign(
        body: ByteArray,
        secret: String,
    ): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(), ALGORITHM))
        return Base64.getEncoder().encodeToString(mac.doFinal(body))
    }

    /** True when [signature] is the signature of [body] under [secret]. Compared in constant time. */
    fun verify(
        body: ByteArray,
        signature: String?,
        secret: String,
    ): Boolean {
        if (signature.isNullOrBlank() || secret.isBlank()) return false
        return MessageDigest.isEqual(sign(body, secret).toByteArray(), signature.trim().toByteArray())
    }
}

/** Connection codes a brand user carries from the brand portal to the app inside Shopify. */
object LinkCode {
    // No 0/O, 1/I/L: codes are typed by hand.
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val GROUP = 4
    private val random = SecureRandom()

    /** A new code such as `MS-7KQ2-XH4P`. */
    fun generate(): String {
        fun group() = (1..GROUP).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return "MS-${group()}-${group()}"
    }

    /** The code as typed (any case, spaces or missing dashes), in its stored form, or null if it can't be one. */
    fun normalise(raw: String?): String? {
        val letters = raw?.uppercase()?.filter { it.isLetterOrDigit() } ?: return null
        val body = letters.removePrefix("MS")
        if (body.length != GROUP * 2 || body.any { it !in ALPHABET }) return null
        return "MS-${body.take(GROUP)}-${body.drop(GROUP)}"
    }
}

/** Indian mobile numbers as Shopify stores them (any format) turned into E.164. */
object IndianPhone {
    private const val LOCAL_DIGITS = 10
    private const val WITH_COUNTRY = 12
    private val MOBILE = Regex("[6-9][0-9]{9}")

    /** `+91XXXXXXXXXX`, or null if [raw] isn't an Indian mobile number. */
    fun normalise(raw: String?): String? {
        var digits = raw?.filter { it.isDigit() } ?: return null
        if (digits.length == WITH_COUNTRY && digits.startsWith("91")) digits = digits.drop(2)
        if (digits.length == LOCAL_DIGITS + 1 && digits.startsWith("0")) digits = digits.drop(1)
        return if (digits.length == LOCAL_DIGITS && MOBILE.matches(digits)) "+91$digits" else null
    }
}

/** SHP-04: the stock shown on Shopify. */
object StockRules {
    /** Available units minus the safety buffer (`shopify.stockBuffer`), never below zero. */
    fun quantityToPush(
        available: Int,
        buffer: Int,
    ): Int = (available - buffer.coerceAtLeast(0)).coerceAtLeast(0)
}

/** Retries of writes to Shopify: `shopify.syncRetryMinutes` × tries, up to `shopify.syncMaxAttempts`. */
object SyncRetry {
    /** Minutes to wait before the next try, or null when [attempts] used up [maxAttempts]. */
    fun delayMinutes(
        attempts: Int,
        maxAttempts: Int,
        retryMinutes: Int,
    ): Long? = if (attempts >= maxAttempts) null else retryMinutes.toLong() * attempts
}

/** Shopify's money strings ("1099.00") in paise. */
object ShopifyMoney {
    private const val DECIMALS = 2

    /** Paise, or null if [raw] isn't a non-negative amount with at most two decimals. */
    fun paise(raw: String?): Long? {
        val value = raw?.trim()?.toBigDecimalOrNull() ?: return null
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > DECIMALS) return null
        return value.movePointRight(DECIMALS).toLong()
    }
}
