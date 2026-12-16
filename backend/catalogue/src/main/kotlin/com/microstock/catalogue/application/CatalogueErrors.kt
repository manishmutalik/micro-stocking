// Error codes of the catalogue module. Codes never change once released.

package com.microstock.catalogue.application

import com.microstock.shared.api.errors.ErrorCode

/** Catalogue-specific error codes. */
object CatalogueErrors {
    /** CAT-02: brand approval attempted before all three checks passed. */
    val CHECKS_INCOMPLETE = ErrorCode("CHECKS_INCOMPLETE", 409)

    /** CAT-01: the SKU breaks a catalogue rule; `details.rejections` lists each reason. */
    val SKU_REJECTED = ErrorCode("SKU_REJECTED", 422)
}
