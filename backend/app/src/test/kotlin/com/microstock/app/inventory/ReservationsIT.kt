// Reservations against real Postgres, including the inventory acceptance test: 100 parallel checkouts
// for the last 10 units produce exactly 10 confirmed orders, and on hand always equals the ledger sum.
// Rules: INV-01, INV-03, INV-04, INV-05, INV-06, INV-07.

package com.microstock.app.inventory

import com.microstock.inventory.api.InventoryApi
import com.microstock.inventory.api.InventoryErrors
import com.microstock.inventory.api.PickProblem
import com.microstock.inventory.api.ReservationLineRequest
import com.microstock.inventory.api.ReservationRequest
import com.microstock.inventory.api.ReservationStatus
import com.microstock.inventory.application.ReservationExpiryJob
import com.microstock.inventory.domain.MovementType
import com.microstock.inventory.infrastructure.JdbcLedger
import com.microstock.inventory.infrastructure.NewMovement
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.seed.PunePilotSeed
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random

class ReservationsIT : InventoryTestSupport() {
    @Autowired lateinit var inventory: InventoryApi

    @Autowired lateinit var ledger: JdbcLedger

    @Autowired lateinit var expiryJob: ReservationExpiryJob

    @Autowired lateinit var jdbc: JdbcClient

    private val asha = PunePilotSeed.STOCKIST_1
    private val area = PunePilotSeed.AREA_BANER

    private fun request(
        sku: String,
        quantity: Int,
    ) = ReservationRequest(OrderId.new(), asha, listOf(ReservationLineRequest(SkuId.parse(sku), quantity)))

    @Test
    fun `100 parallel checkouts for the last 10 units produce exactly 10 confirmed orders (INV-04)`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 10, "RACE-1")
        val pool = Executors.newFixedThreadPool(32)
        val outcomes =
            (1..100)
                .map { Callable { runCatching { inventory.reserve(request(brand.skuId, 1)) } } }
                .let(pool::invokeAll)
                .map { it.get() }
        pool.shutdown()
        val won = outcomes.mapNotNull { it.getOrNull() }
        assertThat(won).hasSize(10)
        assertThat(
            outcomes.mapNotNull {
                (it.exceptionOrNull() as? DomainException)?.code
            },
        ).hasSize(90).containsOnly(InventoryErrors.INSUFFICIENT_STOCK)
        val confirmed = won.map { inventory.confirm(it.id) }
        assertThat(confirmed).allMatch { it.status == ReservationStatus.CONFIRMED }
        assertThat(inventory.availability(SkuId.parse(brand.skuId), area)).isZero()
        assertThat(ledger.batchesOutOfStepWithLedger()).isEmpty()
    }

    @Test
    fun `reserves earliest expiry first and a hold that isn't confirmed in time is released (INV-03, INV-05, INV-06)`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 5, "LATE", goodExpiry(4))
        stockUp(brand, asha, 3, "EARLY", goodExpiry(1))
        val sku = SkuId.parse(brand.skuId)
        val hold = inventory.reserve(request(brand.skuId, 4))
        assertThat(hold.lines.map { it.batchNumber to it.quantity }).containsExactly("EARLY" to 3, "LATE" to 1)
        assertThat(inventory.availabilityAtStockist(sku, asha)).isEqualTo(4)

        jdbc.sql("UPDATE reservations SET expires_at = now() - interval '1 minute' WHERE id = :id").param("id", hold.id.value).update()
        expiryJob.run()
        assertThat(inventory.reservationsForOrder(hold.orderId).single().status).isEqualTo(ReservationStatus.EXPIRED)
        assertThat(inventory.availabilityAtStockist(sku, asha)).isEqualTo(8)
        assertThatThrownBy { inventory.confirm(hold.id) }.hasFieldOrPropertyWithValue("code", InventoryErrors.RESERVATION_CLOSED)
    }

    @Test
    fun `a short-dated batch is never reserved or picked and is flagged for the brand (INV-07, STK-03)`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 2, "GOOD")
        val sku = SkuId.parse(brand.skuId)
        val old = ledger.findOrCreate(PunePilotSeed.CITY_PUNE, BrandId.parse(brand.brandId), sku, asha, "OLD", today.plusDays(10))
        ledger.append(NewMovement(old, MovementType.INBOUND, 20, 0, "test", "test"))
        assertThat(inventory.availabilityAtStockist(sku, asha)).isEqualTo(2)
        assertThatThrownBy {
            inventory.reserve(
                request(brand.skuId, 3),
            )
        }.hasFieldOrPropertyWithValue("code", InventoryErrors.INSUFFICIENT_STOCK)

        val hold = inventory.confirm(inventory.reserve(request(brand.skuId, 2)).id)
        assertThat(inventory.checkPick(hold.id, sku, "OLD").problem).isEqualTo(PickProblem.SHORT_DATED)
        assertThat(inventory.checkPick(hold.id, sku, "GOOD").ok).isTrue()
        val picked = inventory.pick(hold.id, "test", "seed/shelf.png")
        assertThat(picked.status).isEqualTo(ReservationStatus.PICKED)
        val stock = skuStock(brand)
        assertThat(stock["shortDatedUnits"].asInt()).isEqualTo(20)
        assertThat(stock["batches"].first { it["batchNumber"].asString() == "OLD" }["shortDated"].asBoolean()).isTrue()
        assertThat(stock["sellable"].asInt()).isZero()
    }

    @Test
    fun `on hand always equals the sum of the ledger under random operations (INV-01, property-based)`() {
        val brand = newBrandWithSku()
        stockUp(brand, asha, 40, "P-1")
        stockUp(brand, asha, 25, "P-2", goodExpiry(2))
        val sku = SkuId.parse(brand.skuId)
        val random = Random(20261219)
        val open = mutableListOf<com.microstock.inventory.api.ReservationSummary>()
        repeat(120) {
            when (random.nextInt(4)) {
                0 -> runCatching { inventory.reserve(request(brand.skuId, 1 + random.nextInt(6))) }.getOrNull()?.let(open::add)
                1 -> open.removeFirstOrNull()?.let { inventory.release(it.id, "test") }
                2 -> open.removeFirstOrNull()?.let { inventory.pick(inventory.confirm(it.id).id, "test", "seed/shelf.png") }
                else -> open.randomOrNull(random)?.let { inventory.confirm(it.id) }
            }
            assertThat(ledger.batchesOutOfStepWithLedger()).isEmpty()
            val batches = ledger.forSku(sku, asha)
            assertThat(batches).allMatch { it.onHand >= 0 && it.reserved >= 0 && it.reserved <= it.onHand }
            assertThat(inventory.availabilityAtStockist(sku, asha)).isEqualTo(batches.sumOf { it.onHand - it.reserved })
        }
    }
}
