// Decrypts a store's access token for one call to Shopify, renewing it first when it is about to expire.
// Module: integration-shopify (module 9).

package com.microstock.shopify.application

import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shopify.infrastructure.JdbcShops
import com.microstock.shopify.infrastructure.ShopRow
import com.microstock.shopify.infrastructure.StoredToken
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Turns a stored shop into [ShopAccess]. Shopify's offline tokens last about an hour; this renews one with
 * its refresh token shortly before it expires and stores both new tokens. The renewal is saved in the
 * caller's transaction (callers often hold the shop's row lock, so a separate one would wait on it); if
 * that transaction rolls back, the next renewal is refused and the app fetches a new pair ([needsToken]).
 */
@Component
class ShopAccessor(
    private val cipher: DocumentCipher,
    private val shops: JdbcShops,
    private val admin: ShopifyAdmin,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The decrypted access to [shop], or null if it has no token (uninstalled: SHP-05). */
    fun access(shop: ShopRow): ShopAccess? {
        if (shop.token == null) return null
        val current = if (dueForRenewal(shop)) renew(shop) else shop
        return current.token?.let { ShopAccess(current.shopDomain, String(cipher.decrypt(it))) }
    }

    /**
     * True when the app must fetch a new token the next time the brand opens it: an old non-expiring token
     * (Shopify refuses those for new apps), or a refresh token that ran out or was refused.
     */
    fun needsToken(shop: ShopRow): Boolean =
        shop.token != null && (shop.refreshToken == null || shop.refreshExpiresAt?.isBefore(Instant.now(clock)) == true)

    private fun dueForRenewal(shop: ShopRow): Boolean {
        val expires = shop.tokenExpiresAt ?: return false
        return shop.refreshToken != null && expires.isBefore(Instant.now(clock).plus(RENEW_BEFORE))
    }

    @Synchronized
    private fun renew(stale: ShopRow): ShopRow {
        // Another call may have renewed it while this one waited.
        val shop = shops.find(stale.id) ?: return stale
        val refresh = shop.refreshToken
        if (!dueForRenewal(shop) || refresh == null) return shop
        try {
            val renewed = admin.renewToken(shop.shopDomain, String(cipher.decrypt(refresh)))
            val now = Instant.now(clock)
            shops.saveToken(
                shop.id,
                StoredToken(
                    token = cipher.encrypt(renewed.accessToken.toByteArray()),
                    expiresAt = now.plusSeconds(renewed.expiresInSeconds),
                    refreshToken = cipher.encrypt(renewed.refreshToken.toByteArray()),
                    refreshExpiresAt = renewed.refreshExpiresInSeconds?.let(now::plusSeconds),
                ),
            )
        } catch (e: ShopifyCallFailed) {
            if (e.retryable) throw e
            // The refresh token was refused: keep the access token until it lapses and let the app fetch a
            // new pair the next time the brand opens it (needsToken).
            log.warn("Shopify refused to renew the token of {}: {}", shop.shopDomain, e.message)
            shops.saveToken(shop.id, StoredToken(requireNotNull(shop.token), shop.tokenExpiresAt, null, null))
        }
        return requireNotNull(shops.find(shop.id))
    }

    private companion object {
        val RENEW_BEFORE: Duration = Duration.ofMinutes(5)
    }
}
