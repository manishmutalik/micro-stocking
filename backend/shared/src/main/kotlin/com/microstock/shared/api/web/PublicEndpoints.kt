// Lets each module declare which of its endpoints need no sign-in. Module: shared (module 0).

package com.microstock.shared.api.web

/**
 * A module registers one of these as a bean; the app's security configuration permits these
 * paths without a token. Everything else requires a valid JWT.
 *
 * @property module the module declaring the paths
 * @property paths Ant-style path patterns, e.g. `/api/v1/storefront/{slug}` or a trailing double-star wildcard
 */
data class PublicEndpoints(
    val module: String,
    val paths: List<String>,
)
