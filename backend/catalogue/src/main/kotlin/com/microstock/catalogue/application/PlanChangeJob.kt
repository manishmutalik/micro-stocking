// Daily job that starts pending plan changes on the first day of the new billing month.
// Module: catalogue (module 2). Rules: CAT-05.

package com.microstock.catalogue.application

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Runs [BrandService.applyDuePlanChanges] every hour so a change starts soon after midnight in each city. */
@Component
class PlanChangeJob(
    private val brands: BrandService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Applies due plan changes. */
    @Scheduled(cron = "\${microstock.catalogue.plan-change-cron:0 5 * * * *}")
    fun run() {
        val changed = brands.applyDuePlanChanges()
        if (changed > 0) log.info("Started {} pending plan change(s) (CAT-05)", changed)
    }
}
