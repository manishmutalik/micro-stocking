// Spring wiring for the notifications module (module 8): migrations and technical properties.
// Talks to other modules only through their `api` packages.

package com.microstock.notifications

import com.microstock.notifications.domain.Channel
import com.microstock.shared.api.modules.ModuleMigrations
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Technical settings of the notifications module. Business numbers (retries) are Business settings,
 * not these.
 *
 * @property networkName the network's name, for non-customer senders and the small print (NTF-01)
 * @property links where the apps live, for links in messages
 * @property fake switches of the stand-in providers
 */
@ConfigurationProperties("microstock.notifications")
data class NotificationsProperties(
    val networkName: String = "Micro Stockist",
    val links: Links = Links(),
    val fake: Fake = Fake(),
) {
    /**
     * Public addresses of the apps.
     *
     * @property storefront the Storefront, for customers' tracking links (`/t/{token}`)
     * @property brandPortal the brand portal
     * @property opsConsole the ops console
     */
    data class Links(
        val storefront: String = "http://localhost:3000",
        val brandPortal: String = "http://localhost:3001",
        val opsConsole: String = "http://localhost:3002",
    )

    /** @property failingChannels channels whose fake provider fails every send (to try NTF-02 by hand) */
    data class Fake(
        val failingChannels: Set<Channel> = emptySet(),
    )
}

/** Registers the notifications module. */
@Configuration
@EnableConfigurationProperties(NotificationsProperties::class)
class NotificationsModuleConfiguration {
    /** Notifications owns templates, messages and preferences; it runs after every module it reads. */
    @Bean
    fun notificationsMigrations() = ModuleMigrations(module = "notifications", order = 80)
}
