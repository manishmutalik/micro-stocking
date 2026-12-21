package com.microstock.orders.domain

import com.microstock.shared.api.money.Money
import com.microstock.shared.api.time.TimeWindow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class PricingTest {
    private val settings = PricingSettings(Money.ofRupees(59), Money.ofRupees(99), Money.ofRupees(750))
    private val pune = ZoneId.of("Asia/Kolkata")

    private fun lines(vararg rupees: Long) = rupees.map { PricedLine(Money.ofRupees(it), 1) }

    @Test
    fun `ORD-03 pass to customer always charges the delivery fee`() {
        val price = Pricing.price(lines(500, 500), FeePolicy(FeePolicy.Kind.PASS_TO_CUSTOMER), settings, DeliveryOption.SAME_DAY)
        assertThat(price.customerDeliveryFee).isEqualTo(Money.ofRupees(59))
        assertThat(price.brandDeliveryFee).isEqualTo(Money.ZERO)
        assertThat(price.total).isEqualTo(Money.ofRupees(1059))
        assertThat(price.freeDeliveryFrom).isNull()
    }

    @Test
    fun `ORD-03 an absorbing brand still shows a fee under the small-order threshold`() {
        val small = Pricing.price(lines(249, 199), FeePolicy(FeePolicy.Kind.ABSORB), settings, DeliveryOption.SAME_DAY)
        assertThat(small.customerDeliveryFee).isEqualTo(Money.ofRupees(59))
        val large = Pricing.price(lines(500, 300), FeePolicy(FeePolicy.Kind.ABSORB), settings, DeliveryOption.SAME_DAY)
        assertThat(large.customerDeliveryFee).isEqualTo(Money.ZERO)
        assertThat(large.brandDeliveryFee).isEqualTo(Money.ofRupees(59))
    }

    @Test
    fun `CAT-04 absorb above uses the higher of the brand threshold and the small-order threshold`() {
        val policy = FeePolicy(FeePolicy.Kind.ABSORB_ABOVE, Money.ofRupees(1000))
        assertThat(Pricing.price(lines(800), policy, settings, DeliveryOption.SAME_DAY).customerDeliveryFee).isEqualTo(Money.ofRupees(59))
        assertThat(Pricing.price(lines(1000), policy, settings, DeliveryOption.SAME_DAY).customerDeliveryFee).isEqualTo(Money.ZERO)
        val low = FeePolicy(FeePolicy.Kind.ABSORB_ABOVE, Money.ofRupees(300))
        assertThat(Pricing.price(lines(400), low, settings, DeliveryOption.SAME_DAY).freeDeliveryFrom).isEqualTo(Money.ofRupees(750))
    }

    @Test
    fun `ORD-04 express adds the express fee for the customer`() {
        val price = Pricing.price(lines(249, 199), FeePolicy(FeePolicy.Kind.PASS_TO_CUSTOMER), settings, DeliveryOption.EXPRESS)
        assertThat(price.expressFee).isEqualTo(Money.ofRupees(99))
        assertThat(price.total).isEqualTo(Money.ofRupees(606))
    }

    @Test
    fun `ORD-04 the same-day slot moves to tomorrow once the window has started`() {
        val window = TimeWindow(LocalTime.of(18, 0), LocalTime.of(21, 0))
        val morning = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, pune)
        assertThat(Pricing.sameDaySlot(morning, window).label).isEqualTo("Today, 6–9 pm")
        val evening = morning.withHour(18)
        val slot = Pricing.sameDaySlot(evening, window)
        assertThat(slot.label).isEqualTo("Tomorrow, 6–9 pm")
        assertThat(slot.date).isEqualTo(morning.toLocalDate().plusDays(1))
    }

    @Test
    fun `DSP-04 same-day orders close one plan lead before the window starts`() {
        val window = TimeWindow(LocalTime.of(18, 0), LocalTime.of(21, 0))
        val lead = Duration.ofMinutes(60)
        val beforeCutOff = ZonedDateTime.of(2026, 12, 19, 16, 59, 0, 0, pune)
        assertThat(Pricing.sameDaySlot(beforeCutOff, window, lead).dayLabel).isEqualTo("Today")
        assertThat(Pricing.sameDaySlot(beforeCutOff.withHour(17).withMinute(0), window, lead).dayLabel).isEqualTo("Tomorrow")
        // A lead longer than the time since midnight leaves no same-day ordering at all.
        val early = TimeWindow(LocalTime.of(0, 30), LocalTime.of(3, 0))
        assertThat(Pricing.sameDaySlot(beforeCutOff.withHour(0).withMinute(0), early, lead).dayLabel).isEqualTo("Tomorrow")
    }

    @Test
    fun `time labels share am or pm only when both ends have it`() {
        assertThat(TimeLabels.range(LocalTime.of(11, 0), LocalTime.of(14, 0))).isEqualTo("11 am–2 pm")
        assertThat(TimeLabels.range(LocalTime.of(18, 30), LocalTime.of(21, 0))).isEqualTo("6:30–9 pm")
    }
}
