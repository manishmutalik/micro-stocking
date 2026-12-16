// Unit tests for brand verification, delivery-fee policy, plan changes and sign-up formats.
// Module: catalogue (module 2). Rules: CAT-02, CAT-04, CAT-05.

package com.microstock.catalogue

import com.microstock.catalogue.api.BrandCheck
import com.microstock.catalogue.api.BrandPlan
import com.microstock.catalogue.domain.BrandFormats
import com.microstock.catalogue.domain.BrandVerification
import com.microstock.catalogue.domain.CheckStatus
import com.microstock.catalogue.domain.DeliveryFeePolicy
import com.microstock.catalogue.domain.PlanChanges
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.money.Money
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

class BrandRulesTest {
    @Test
    fun `a brand can be approved only with GST, FSSAI licence and bank account all approved (CAT-02)`() {
        val all = BrandCheck.entries.associateWith { CheckStatus.APPROVED }
        assertThat(BrandVerification(all).canApprove).isTrue()
        BrandCheck.entries.forEach { check ->
            assertThat(BrandVerification(all + (check to CheckStatus.PENDING)).canApprove).isFalse()
            assertThat(BrandVerification(all - check).outstanding).containsExactly(check)
        }
    }

    @Test
    fun `the delivery-fee policy is pass to customer, absorb, or absorb above a brand-set value (CAT-04)`() {
        assertThat(DeliveryFeePolicy.of("PASS_TO_CUSTOMER", null)).isEqualTo(DeliveryFeePolicy.PassToCustomer)
        assertThat(DeliveryFeePolicy.of("ABSORB", null)).isEqualTo(DeliveryFeePolicy.Absorb)
        assertThat(DeliveryFeePolicy.of("ABSORB_ABOVE", 49_900)).isEqualTo(DeliveryFeePolicy.AbsorbAbove(Money(49_900)))
        assertThatThrownBy { DeliveryFeePolicy.of("ABSORB_ABOVE", null) }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy { DeliveryFeePolicy.of("ABSORB", 100) }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy { DeliveryFeePolicy.of("SPLIT", null) }.isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `a plan change takes effect from the next billing month (CAT-05)`() {
        assertThat(PlanChanges.effectiveFrom(LocalDate.of(2026, 12, 16))).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(PlanChanges.effectiveFrom(LocalDate.of(2027, 1, 1))).isEqualTo(LocalDate.of(2027, 2, 1))
    }

    @Test
    fun `only Storefront to Fulfil is an allowed plan move for now (CAT-05)`() {
        assertThat(PlanChanges.isAllowed(BrandPlan.STOREFRONT, BrandPlan.FULFIL)).isTrue()
        assertThat(PlanChanges.isAllowed(BrandPlan.FULFIL, BrandPlan.STOREFRONT)).isFalse()
        assertThat(PlanChanges.isAllowed(BrandPlan.FULFIL, BrandPlan.FULFIL)).isFalse()
    }

    @Test
    fun `sign-up numbers are tidied and checked`() {
        assertThat(BrandFormats.gstin(" 27abcde1234f1z5 ")).isEqualTo("27ABCDE1234F1Z5")
        assertThat(BrandFormats.fssai("1150 0000 0000 01")).isEqualTo("11500000000001")
        assertThat(BrandFormats.ifsc("hdfc0001234")).isEqualTo("HDFC0001234")
        assertThat(BrandFormats.slugFrom("Millet Mornings!")).isEqualTo("millet-mornings")
        assertThatThrownBy { BrandFormats.gstin("27ABCDE1234F1Z") }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy { BrandFormats.ifsc("HDFC1001234") }.isInstanceOf(ValidationException::class.java)
        assertThatThrownBy { BrandFormats.slug("No Spaces") }.isInstanceOf(ValidationException::class.java)
    }
}
