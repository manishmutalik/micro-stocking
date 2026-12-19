// Scheduled inventory jobs. Module: inventory (module 3). Rules: INV-05 (holds expire), INV-07 (near-expiry
// batches are flagged for the brand to pull back).

package com.microstock.inventory.application

import com.microstock.inventory.api.BatchNearExpiry
import com.microstock.inventory.api.INVENTORY_MODULE
import com.microstock.inventory.domain.ShelfLife
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.JdbcReservations
import com.microstock.shared.api.events.EventOutbox
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** INV-05: releases holds that weren't confirmed within `reservation.holdMinutes`. */
@Component
class ReservationExpiryJob(
    private val reservations: JdbcReservations,
    private val service: ReservationService,
    private val context: InventoryContext,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Expires overdue holds, each in its own transaction so one failure doesn't block the rest. */
    @Scheduled(fixedDelayString = "\${microstock.inventory.reservation-expiry-interval:30s}")
    fun run(): Int {
        val due = reservations.expiredActive(context.now(), BATCH)
        due.forEach(service::expire)
        if (due.isNotEmpty()) log.info("Released {} expired stock hold(s) (INV-05)", due.size)
        return due.size
    }

    private companion object {
        /** Technical batch size per run, not a business rule. */
        const val BATCH = 500
    }
}

/** INV-07: flags batches that dropped under `shelfLife.minDaysAtDispatch` with `BatchNearExpiry`, once each. */
@Service
class NearExpiryScanner(
    private val ledger: JdbcLedger,
    private val context: InventoryContext,
    private val outbox: EventOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Runs every hour (and on demand in tests). */
    @Scheduled(cron = "\${microstock.inventory.near-expiry-cron:0 15 * * * *}")
    @Transactional
    fun run(): Int {
        val flagged =
            ledger.unflaggedWithStock().filter { b ->
                !ShelfLife.sellable(b.expiryDate, context.today(b.cityId), context.minDaysAtDispatch(b.cityId))
            }
        flagged.forEach { b ->
            ledger.markNearExpiryFlagged(b.id)
            outbox.append(
                INVENTORY_MODULE,
                BatchNearExpiry(b.id, b.skuId, b.brandId, b.stockistId, b.batchNumber, b.expiryDate, b.onHand, b.cityId),
            )
        }
        if (flagged.isNotEmpty()) log.info("Flagged {} near-expiry batch(es) (INV-07)", flagged.size)
        return flagged.size
    }
}
