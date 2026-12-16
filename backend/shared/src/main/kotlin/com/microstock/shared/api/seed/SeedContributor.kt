// Local seed data: each module seeds its own tables. Module: shared (module 0).

package com.microstock.shared.api.seed

/**
 * Implemented by each module that contributes local/demo seed data (1 city, 1 area,
 * 3 stockists, 3 brands, 20 SKUs). Seeding must be safe to run on every start.
 */
interface SeedContributor {
    /** Module name, e.g. `catalogue`. */
    val module: String

    /** Lower runs first; modules referenced by others' seed rows go first. */
    val order: Int

    /** Inserts the module's seed rows if they are missing. */
    fun seed()

    /** Row counts of the module's seeded tables, e.g. `{"brands": 3}`, for the status endpoint. */
    fun counts(): Map<String, Long>
}
