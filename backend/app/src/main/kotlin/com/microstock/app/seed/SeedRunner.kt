// Runs every module's local seed on startup when `microstock.seed.enabled` is true. Module: app.

package com.microstock.app.seed

import com.microstock.shared.api.seed.SeedContributor
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Calls each [SeedContributor] in order. Seeding is idempotent, so it runs on every start. */
@Component
class SeedRunner(
    private val contributors: List<SeedContributor>,
    @org.springframework.beans.factory.annotation.Value("\${microstock.seed.enabled:false}")
    private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Seeds once the application is ready. */
    @EventListener(ApplicationReadyEvent::class)
    fun seedOnStartup() {
        if (!enabled) return
        seedAll()
    }

    /** Seeds every module now; used by tests too. */
    fun seedAll() {
        contributors.sortedBy { it.order }.forEach {
            it.seed()
            log.info("Seeded module {}: {}", it.module, it.counts())
        }
    }
}
