// Public status endpoint the app shells call to show they're connected. Module: app.

package com.microstock.app.system

import com.microstock.shared.api.seed.SeedContributor
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Backend status.
 *
 * @property status always `UP` when the backend answers
 * @property data row counts of seeded data per table, e.g. `{"brands": 3, "skus": 20}`
 */
data class SystemStatus(
    val status: String,
    val data: Map<String, Long>,
)

/** `GET /api/v1/system/status`: liveness plus seed data counts. No personal data. */
@RestController
@RequestMapping("/api/v1/system")
class SystemStatusController(
    private val contributors: List<SeedContributor>,
) {
    /** Returns `UP` and how many cities, areas, stockists, brands and SKUs exist. */
    @GetMapping("/status")
    fun status(): SystemStatus =
        SystemStatus(
            status = "UP",
            data = contributors.sortedBy { it.order }.fold(sortedMapOf()) { all, c -> all.apply { putAll(c.counts()) } },
        )
}
