// Decrypts a store's access token for one call to Shopify. Module: integration-shopify (module 9).

package com.microstock.shopify.application

import com.microstock.shared.api.crypto.DocumentCipher
import com.microstock.shopify.infrastructure.ShopRow
import org.springframework.stereotype.Component

/** Turns a stored shop into [ShopAccess]. */
@Component
class ShopAccessor(
    private val cipher: DocumentCipher,
) {
    /** The decrypted access to [shop], or null if it has no token (uninstalled: SHP-05). */
    fun access(shop: ShopRow): ShopAccess? = shop.token?.let { ShopAccess(shop.shopDomain, String(cipher.decrypt(it))) }
}
