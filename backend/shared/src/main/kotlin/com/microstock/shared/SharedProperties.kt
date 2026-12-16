// Technical configuration of the shared foundations (not Business settings: no prices or limits here).
// Module: shared (module 0). Bound from `microstock.*` in application.yml.

package com.microstock.shared

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Technical knobs for the shared module. Business numbers never go here; they live in the
 * `settings` table (see [com.microstock.shared.api.settings.SettingsService]).
 */
@Suppress("MagicNumber") // technical defaults only; application.yml sets every value explicitly
@ConfigurationProperties(prefix = "microstock")
data class SharedProperties(
    val auth: Auth = Auth(),
    val outbox: Outbox = Outbox(),
    val idempotency: Idempotency = Idempotency(),
    val settings: Settings = Settings(),
    val documents: Documents = Documents(),
) {
    /**
     * @property jwtSecret HMAC key for signing tokens; at least 32 bytes. Set from a secret store in AWS.
     * @property issuer value of the `iss` claim
     * @property tokenTtl how long an access token is valid
     */
    data class Auth(
        val jwtSecret: String = "",
        val issuer: String = "microstock",
        val tokenTtl: Duration = Duration.ofHours(12),
    )

    /**
     * @property relayInterval how often the relay looks for unpublished events
     * @property batchSize events published per relay run
     */
    data class Outbox(
        val relayInterval: Duration = Duration.ofSeconds(1),
        val batchSize: Int = 100,
    )

    /** @property inProgressLease after this long, a call that never finished may be retried */
    data class Idempotency(
        val inProgressLease: Duration = Duration.ofMinutes(2),
    )

    /** @property cacheTtl how long a setting value is cached before being re-read */
    data class Settings(
        val cacheTtl: Duration = Duration.ofSeconds(30),
    )

    /**
     * @property encryptionKey base64 AES-256 key for documents at rest (IDN-04); the app refuses to start without it
     * @property keyVersion label stored with each encrypted document, for key rotation
     */
    data class Documents(
        val encryptionKey: String = "",
        val keyVersion: String = "v1",
    )
}
