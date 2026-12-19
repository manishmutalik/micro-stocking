// Unit tests for inbound planning: the suggested split and carton labels (brand portal `stock`).

package com.microstock.inventory

import com.microstock.inventory.domain.InboundPlanning
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class InboundPlanningTest {
    @Test
    fun `suggests whole cartons spread evenly, extra cartons to whoever holds least`() {
        val split = InboundPlanning.suggestSplit(units = 120, unitsPerCarton = 24, stockists = listOf("A" to 30, "B" to 0, "C" to 10))
        assertThat(split).isEqualTo(mapOf("B" to 48, "C" to 48, "A" to 24))
        assertThat(split.values.sum()).isEqualTo(120)
    }

    @Test
    fun `a part carton goes to the next stockist in need`() {
        assertThat(InboundPlanning.suggestSplit(30, 24, listOf("A" to 5, "B" to 1))).isEqualTo(mapOf("B" to 24, "A" to 6))
        assertThat(InboundPlanning.suggestSplit(10, 24, emptyList<Pair<String, Int>>())).isEmpty()
    }

    @Test
    fun `splits units into cartons and makes readable unique label codes`() {
        assertThat(InboundPlanning.cartons(50, 24)).containsExactly(24, 24, 2)
        val codes = (1..500).map { InboundPlanning.newLabelCode() }
        assertThat(codes).doesNotHaveDuplicates().allMatch { it.matches(Regex("MS-[2-9A-HJKMNP-TV-Z]{8}")) }
    }
}
