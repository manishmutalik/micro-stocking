// Base class for shared integration tests: a real Postgres + PostGIS in a container.

package com.microstock.shared.integration

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** Starts one Postgres container for all shared integration tests. */
@SpringBootTest(classes = [SharedTestApplication::class])
@Import(PostgresIntegrationTest.Containers::class)
abstract class PostgresIntegrationTest {
    /** The database container, shared across test classes. */
    @TestConfiguration(proxyBeanMethods = false)
    class Containers {
        @Bean
        @ServiceConnection
        fun postgres(): PostgreSQLContainer = PostgreSQLContainer(POSTGIS)

        companion object {
            val POSTGIS: DockerImageName = DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres")
        }
    }
}
