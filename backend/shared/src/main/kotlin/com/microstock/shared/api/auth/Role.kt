// The five roles of the network. Module: shared (module 0). Rules: IDN-03, OPS-02.

package com.microstock.shared.api.auth

/**
 * A role carried in the JWT `roles` claim. The claim uses the lower-case [claimValue].
 *
 * [ADMIN] includes everything [OPS] may do (OPS-02: ops run daily operations; only admins change
 * settings, run payouts or approve large write-offs). See docs/decisions/0005-jwt-auth-and-roles.md.
 */
enum class Role(
    val claimValue: String,
) {
    CUSTOMER("customer"),
    STOCKIST("stockist"),
    BRAND_USER("brand_user"),
    OPS("ops"),
    ADMIN("admin"),
    ;

    /** The Spring Security authority name, e.g. `ROLE_BRAND_USER`. */
    val authority: String get() = "ROLE_$name"

    companion object {
        /** Parses a claim value such as `brand_user`; null if unknown. */
        fun fromClaim(value: String): Role? = entries.firstOrNull { it.claimValue == value }
    }
}
