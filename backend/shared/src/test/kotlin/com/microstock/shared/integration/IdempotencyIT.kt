// Integration tests for idempotency keys. Module: shared.

package com.microstock.shared.integration

import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.idempotency.IdempotencyService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class CreatedThing(
    val id: String,
    val amountPaise: Long,
)

class IdempotencyIT : PostgresIntegrationTest() {
    @Autowired lateinit var idempotency: IdempotencyService

    private fun key() = UUID.randomUUID().toString()

    @Test
    fun `a retried request returns the first result without running the action again`() {
        val key = key()
        val runs = AtomicInteger()
        val fingerprint = IdempotencyService.fingerprint("cart-1", 17900)
        val first =
            idempotency.execute("test.create", key, fingerprint, CreatedThing::class.java) {
                CreatedThing("thing-${runs.incrementAndGet()}", 17900)
            }
        val second =
            idempotency.execute("test.create", key, fingerprint, CreatedThing::class.java) {
                CreatedThing("thing-${runs.incrementAndGet()}", 17900)
            }
        assertThat(second).isEqualTo(first)
        assertThat(runs.get()).isEqualTo(1)
    }

    @Test
    fun `the same key with a different request is refused`() {
        val key = key()
        idempotency.execute("test.create", key, "a", CreatedThing::class.java) { CreatedThing("x", 1) }
        assertThatThrownBy { idempotency.execute("test.create", key, "b", CreatedThing::class.java) { CreatedThing("y", 2) } }
            .isInstanceOfSatisfying(DomainException::class.java) { assertThat(it.code).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED) }
    }

    @Test
    fun `a failed action releases the key so the client can retry`() {
        val key = key()
        assertThatThrownBy {
            idempotency.execute("test.create", key, "f", CreatedThing::class.java) { error("gateway timeout") }
        }.hasMessage("gateway timeout")
        val retried = idempotency.execute("test.create", key, "f", CreatedThing::class.java) { CreatedThing("ok", 1) }
        assertThat(retried.id).isEqualTo("ok")
    }

    @Test
    fun `keys are separate per scope`() {
        val key = key()
        val a = idempotency.execute("test.a", key, "f", CreatedThing::class.java) { CreatedThing("a", 1) }
        val b = idempotency.execute("test.b", key, "f", CreatedThing::class.java) { CreatedThing("b", 1) }
        assertThat(a.id).isEqualTo("a")
        assertThat(b.id).isEqualTo("b")
    }

    @Test
    fun `concurrent requests with one key run the action once`() {
        val key = key()
        val runs = AtomicInteger()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        val results =
            (1..8).map {
                pool.submit<Result<CreatedThing>> {
                    start.await()
                    runCatching {
                        idempotency.execute("test.concurrent", key, "f", CreatedThing::class.java) {
                            Thread.sleep(200)
                            CreatedThing("only-${runs.incrementAndGet()}", 1)
                        }
                    }
                }
            }
        start.countDown()
        val outcomes = results.map { it.get(10, TimeUnit.SECONDS) }
        pool.shutdown()
        assertThat(runs.get()).isEqualTo(1)
        outcomes.filter { it.isFailure }.forEach {
            assertThat((it.exceptionOrNull() as DomainException).code).isEqualTo(ErrorCode.IDEMPOTENT_REQUEST_IN_PROGRESS)
        }
    }

    @Test
    fun `a blank key is refused`() {
        assertThatThrownBy { idempotency.execute("test.create", " ", "f", CreatedThing::class.java) { CreatedThing("x", 1) } }
            .isInstanceOfSatisfying(DomainException::class.java) { assertThat(it.code).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_MISSING) }
    }
}
