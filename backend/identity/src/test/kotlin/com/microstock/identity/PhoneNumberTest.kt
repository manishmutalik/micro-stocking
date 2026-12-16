// Unit tests for phone number parsing. Module: identity (module 1). Rules: IDN-01 (limits per phone).

package com.microstock.identity

import com.microstock.identity.domain.PhoneNumber
import com.microstock.shared.api.errors.ValidationException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class PhoneNumberTest {
    @Test
    fun `the same number typed different ways is one phone, so the per-phone OTP limit can't be dodged (IDN-01)`() {
        val forms = listOf("9876543210", "+91 98765 43210", "09876543210", "91-9876543210")
        assertThat(forms.map { PhoneNumber.parse(it).value }.toSet()).containsExactly("+919876543210")
    }

    @Test
    fun `non-mobile numbers are refused`() {
        listOf("12345", "5876543210", "98765432101234", "").forEach {
            assertThatThrownBy { PhoneNumber.parse(it) }.isInstanceOf(ValidationException::class.java)
        }
    }

    @Test
    fun `masked numbers show only the last 4 digits`() {
        assertThat(PhoneNumber.parse("9876543210").masked()).isEqualTo("+91******3210")
    }
}
