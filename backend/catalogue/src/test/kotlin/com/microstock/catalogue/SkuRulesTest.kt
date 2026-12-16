// Unit tests for which products the network accepts. Module: catalogue (module 2). Rules: CAT-01, BRP-04.

package com.microstock.catalogue

import com.microstock.catalogue.domain.SkuCandidate
import com.microstock.catalogue.domain.SkuRules
import com.microstock.shared.api.money.Money
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SkuRulesTest {
    private val good =
        SkuCandidate(
            shelfLifeMonths = 12,
            coldChain = false,
            mrp = Money.ofRupees(199),
            sellingPrice = Money.ofRupees(179),
            weightGrams = 90,
        )

    @Test
    fun `a 12-month shelf-stable SKU is accepted (CAT-01)`() {
        assertThat(SkuRules.rejections(good, minShelfLifeMonths = 12)).isEmpty()
    }

    @Test
    fun `a 10-month shelf-life SKU is rejected with a clear message (CAT-01, BRP-04)`() {
        val rejections = SkuRules.rejections(good.copy(shelfLifeMonths = 10), minShelfLifeMonths = 12)
        assertThat(rejections.map { it.message }).containsExactly("Shelf life must be at least 12 months.")
    }

    @Test
    fun `the minimum comes from the setting, not the code (CAT-01)`() {
        assertThat(SkuRules.rejections(good.copy(shelfLifeMonths = 10), minShelfLifeMonths = 9)).isEmpty()
    }

    @Test
    fun `a SKU that needs a cold chain is rejected (CAT-01)`() {
        assertThat(SkuRules.rejections(good.copy(coldChain = true), 12).map { it.field }).containsExactly("coldChain")
    }

    @Test
    fun `a selling price above MRP is rejected`() {
        assertThat(SkuRules.rejections(good.copy(sellingPrice = Money.ofRupees(200)), 12).map { it.field }).containsExactly("sellingPrice")
    }
}
