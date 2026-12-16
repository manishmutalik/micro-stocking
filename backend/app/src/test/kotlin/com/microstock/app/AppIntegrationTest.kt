// Base class for whole-backend integration tests: Postgres + PostGIS and Redis in containers.

package com.microstock.app

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.auth.TokenIssuer
import com.microstock.shared.api.ids.UserId
import com.redis.testcontainers.RedisContainer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** Boots the full backend against real Postgres and Redis. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AppIntegrationTest.Containers::class)
abstract class AppIntegrationTest {
    @Autowired lateinit var mockMvc: MockMvc

    @Autowired lateinit var tokens: TokenIssuer

    /** A bearer header for a user with [roles]. */
    fun bearer(vararg roles: Role): String = "Bearer " + tokens.issue(AuthenticatedUser(UserId.new(), roles.toSet())).token

    /** Containers shared by every test class. */
    @TestConfiguration(proxyBeanMethods = false)
    class Containers {
        @Bean
        @ServiceConnection
        fun postgres(): PostgreSQLContainer =
            PostgreSQLContainer(DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"))

        @Bean
        @ServiceConnection(name = "redis")
        fun redis(): RedisContainer = RedisContainer(DockerImageName.parse("redis:7-alpine"))
    }
}
