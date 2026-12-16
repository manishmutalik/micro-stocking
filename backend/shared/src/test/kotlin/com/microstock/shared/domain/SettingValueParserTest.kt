// Tests for setting value validation. Module: shared.

package com.microstock.shared.domain

import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.domain.settings.SettingValueParser
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class SettingValueParserTest {
    @Test
    fun `accepts well-formed values for each type`() {
        assertThatCode {
            SettingValueParser.validate(SettingKey.FEES_DELIVERY_PER_ORDER, "5900")
            SettingValueParser.validate(SettingKey.PLAN_FULFIL_COMMISSION_PCT, "900")
            SettingValueParser.validate(SettingKey.RESERVATION_HOLD_MINUTES, "15")
            SettingValueParser.validate(SettingKey.DELIVERY_SAME_DAY_WINDOW, "18:00-21:00")
        }.doesNotThrowAnyException()
    }

    @Test
    fun `refuses rupees with decimals because money is integer paise (PAY-01)`() {
        assertThatThrownBy { SettingValueParser.validate(SettingKey.FEES_DELIVERY_PER_ORDER, "59.00") }
            .isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `refuses a percentage above 100`() {
        assertThatThrownBy { SettingValueParser.validate(SettingKey.CARRIER_MAX_SHARE_PCT, "10001") }
            .isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `refuses a malformed time window with a plain message`() {
        assertThatThrownBy { SettingValueParser.validate(SettingKey.DELIVERY_SAME_DAY_WINDOW, "6pm-9pm") }
            .isInstanceOf(ValidationException::class.java)
            .hasMessageContaining("HH:mm-HH:mm")
    }
}
