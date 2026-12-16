// Idempotency keys stored in Postgres. Module: shared (module 0). See docs/decisions/0007-idempotency.md.

package com.microstock.shared.infrastructure.idempotency

import com.microstock.shared.SharedProperties
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.idempotency.IdempotencyService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant

/**
 * [IdempotencyService] backed by the `idempotency_keys` table.
 *
 * The key is claimed in its own short transaction before the action runs, so two concurrent
 * requests with one key can't both run the action. A claim that is never completed (the app
 * crashed) expires after `microstock.idempotency.in-progress-lease` and may be taken over.
 */
@Component
class JdbcIdempotencyService(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
    private val properties: SharedProperties,
    private val clock: Clock,
    transactionManager: PlatformTransactionManager,
) : IdempotencyService {
    private val ownTransaction =
        TransactionTemplate(transactionManager).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
        }

    override fun <T : Any> execute(
        scope: String,
        key: String,
        requestFingerprint: String,
        resultType: Class<T>,
        action: () -> T,
    ): T {
        validateKey(key)
        val stored = ownTransaction.execute { claimOrLoad(scope, key, requestFingerprint) }
        if (stored != null) return objectMapper.readValue(stored, resultType)

        val result =
            try {
                action()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Release the claim so the client may retry with the same key.
                ownTransaction.executeWithoutResult { release(scope, key) }
                throw e
            }
        ownTransaction.executeWithoutResult { complete(scope, key, objectMapper.writeValueAsString(result)) }
        return result
    }

    // Returns the stored result JSON on a replay, or null when this call now owns the key.
    private fun claimOrLoad(
        scope: String,
        key: String,
        fingerprint: String,
    ): String? {
        val now = Instant.now(clock)
        val claimed =
            jdbc
                .sql(
                    """
                    INSERT INTO idempotency_keys (scope, idempotency_key, request_fingerprint, status, locked_until)
                    VALUES (:scope, :key, :fingerprint, 'IN_PROGRESS', :lockedUntil)
                    ON CONFLICT (scope, idempotency_key) DO UPDATE
                        SET locked_until = EXCLUDED.locked_until, created_at = now()
                        WHERE idempotency_keys.status = 'IN_PROGRESS' AND idempotency_keys.locked_until < :now
                          AND idempotency_keys.request_fingerprint = EXCLUDED.request_fingerprint
                    """.trimIndent(),
                ).param("scope", scope)
                .param("key", key)
                .param("fingerprint", fingerprint)
                .param("lockedUntil", Timestamp.from(now.plus(properties.idempotency.inProgressLease)))
                .param("now", Timestamp.from(now))
                .update() == 1
        if (claimed) return null
        return existingResult(scope, key, fingerprint)
    }

    private fun existingResult(
        scope: String,
        key: String,
        fingerprint: String,
    ): String {
        val row =
            jdbc
                .sql(
                    "SELECT request_fingerprint, status, result_json::text AS result FROM idempotency_keys " +
                        "WHERE scope = :scope AND idempotency_key = :key",
                ).param("scope", scope)
                .param("key", key)
                .query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getString(3)) }
                .single()
        val (storedFingerprint, status, result) = row
        if (storedFingerprint != fingerprint) {
            throw DomainException(
                ErrorCode.IDEMPOTENCY_KEY_REUSED,
                "This idempotency key was already used for a different request. Use a new key.",
                mapOf("scope" to scope),
            )
        }
        if (status != "COMPLETED") {
            throw DomainException(
                ErrorCode.IDEMPOTENT_REQUEST_IN_PROGRESS,
                "The same request is still being processed. Try again in a moment.",
                mapOf("scope" to scope),
            )
        }
        return result
    }

    private fun complete(
        scope: String,
        key: String,
        resultJson: String,
    ) {
        jdbc
            .sql(
                """
                UPDATE idempotency_keys SET status = 'COMPLETED', result_json = CAST(:result AS jsonb), completed_at = now()
                WHERE scope = :scope AND idempotency_key = :key
                """.trimIndent(),
            ).param("result", resultJson)
            .param("scope", scope)
            .param("key", key)
            .update()
    }

    private fun release(
        scope: String,
        key: String,
    ) {
        jdbc
            .sql("DELETE FROM idempotency_keys WHERE scope = :scope AND idempotency_key = :key AND status = 'IN_PROGRESS'")
            .param("scope", scope)
            .param("key", key)
            .update()
    }

    private fun validateKey(key: String) {
        if (key.isBlank()) {
            throw DomainException(ErrorCode.IDEMPOTENCY_KEY_MISSING, "An Idempotency-Key header is required for this call.")
        }
        if (key.length > IdempotencyService.MAX_KEY_LENGTH) {
            throw ValidationException("The idempotency key must be at most ${IdempotencyService.MAX_KEY_LENGTH} characters.")
        }
    }
}
