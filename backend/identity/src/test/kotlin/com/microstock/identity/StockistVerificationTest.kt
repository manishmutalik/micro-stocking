// Unit tests for the five stockist checks. Module: identity (module 1). Rules: IDN-02.

package com.microstock.identity

import com.microstock.identity.api.StockistCheck
import com.microstock.identity.domain.CheckStatus
import com.microstock.identity.domain.StockistVerification
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class StockistVerificationTest {
    @Test
    fun `a stockist can be approved only when ID, address, police, society NOC and FSSAI are all approved (IDN-02)`() {
        val allApproved = StockistCheck.entries.associateWith { CheckStatus.APPROVED }
        assertThat(StockistVerification(allApproved).canApprove).isTrue()
        StockistCheck.entries.forEach { missing ->
            listOf(CheckStatus.PENDING, CheckStatus.REJECTED).forEach { status ->
                val verification = StockistVerification(allApproved + (missing to status))
                assertThat(verification.canApprove).describedAs("$missing $status").isFalse()
                assertThat(verification.outstanding).containsExactly(missing)
            }
        }
    }

    @Test
    fun `checks with no document count as missing (IDN-02)`() {
        val verification = StockistVerification(mapOf(StockistCheck.ID_PROOF to CheckStatus.APPROVED))
        assertThat(verification.approvedCount).isEqualTo(1)
        assertThat(verification.checks[StockistCheck.SOCIETY_NOC]).isEqualTo(CheckStatus.MISSING)
        assertThat(verification.canApprove).isFalse()
    }
}
