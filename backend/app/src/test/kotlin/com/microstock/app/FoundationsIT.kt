// Whole-backend checks for module 0: seed data, city_id on every table, health, OpenAPI export.

package com.microstock.app

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import java.io.File

class FoundationsIT : AppIntegrationTest() {
    @Autowired lateinit var jdbc: JdbcClient

    @Test
    fun `seeds 1 city, 1 area, 3 stockists, 3 brands and 20 SKUs`() {
        mockMvc
            .get("/api/v1/system/status")
            .andExpect {
                status { isOk() }
                jsonPath("$.status") { value("UP") }
                jsonPath("$.data.cities") { value(1) }
                jsonPath("$.data.areas") { value(1) }
                jsonPath("$.data.stockists") { value(3) }
                jsonPath("$.data.brands") { value(3) }
                jsonPath("$.data.skus") { value(20) }
            }
    }

    @Test
    fun `every table carries a city_id column`() {
        val missing =
            jdbc
                .sql(
                    """
                    SELECT t.table_name FROM information_schema.tables t
                    WHERE t.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                      AND t.table_name NOT LIKE 'flyway_history_%' AND t.table_name <> 'spatial_ref_sys'
                      AND NOT EXISTS (SELECT 1 FROM information_schema.columns c
                                      WHERE c.table_name = t.table_name AND c.column_name = 'city_id')
                    """.trimIndent(),
                ).query(String::class.java)
                .list()
        assertThat(missing).isEmpty()
    }

    @Test
    fun `seed stockists sit inside the seed area polygon`() {
        val outside =
            jdbc
                .sql("SELECT count(*) FROM stockist_profiles s WHERE NOT ST_Covers((SELECT boundary FROM areas LIMIT 1), s.location)")
                .query(Long::class.java)
                .single()
        assertThat(outside).isZero()
    }

    @Test
    fun `health endpoint is public`() {
        mockMvc.get("/actuator/health").andExpect { status { isOk() } }
    }

    @Test
    fun `exports the OpenAPI spec for the TypeScript client`() {
        val result = mockMvc.get("/v3/api-docs").andExpect { status { isOk() } }.andReturn()
        val json = result.response.contentAsString
        assertThat(json).contains("/api/v1/settings").contains("/api/v1/system/status")
        System.getProperty("openapi.output")?.let { File(it).apply { parentFile.mkdirs() }.writeText(json) }
    }
}
