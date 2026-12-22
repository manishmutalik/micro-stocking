// Unit tests for storage by day count. Rules: PAY-02, PAY-05.

package com.microstock.inventory

import com.microstock.inventory.domain.BEFORE_PERIOD
import com.microstock.inventory.domain.StorageDays
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class StorageDaysTest {
    @Test
    fun `units held all month count every day (PAY-02)`() {
        assertThat(StorageDays.held(mapOf(BEFORE_PERIOD to 40), 30)).isEqualTo(40 to 1_200L)
    }

    @Test
    fun `units that arrived during the month count from their arrival day (PAY-02)`() {
        assertThat(StorageDays.held(mapOf(20 to 10), 30)).isEqualTo(10 to 100L)
    }

    @Test
    fun `units sold before month end are not charged, and new stock isn't back-dated (PAY-02)`() {
        // 40 at the start, 30 sold on day 5, 20 more on day 20: 10 units stayed 30 days, 20 units 10 days.
        assertThat(StorageDays.held(mapOf(BEFORE_PERIOD to 40, 5 to -30, 20 to 20), 30)).isEqualTo(30 to 500L)
    }

    @Test
    fun `an empty shelf at month end costs nothing (PAY-02)`() {
        assertThat(StorageDays.held(mapOf(BEFORE_PERIOD to 40, 29 to -40), 30)).isEqualTo(0 to 0L)
    }
}
