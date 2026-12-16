// Integration tests for the settings service against Postgres. Module: shared.
// Rules: OPS-01, OPS-02, ORD-05, and the seeded Business settings table.

package com.microstock.shared.integration

import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.errors.ValidationException
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.UserId
import com.microstock.shared.api.money.BasisPoints
import com.microstock.shared.api.money.Money
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingNotSetException
import com.microstock.shared.api.settings.SettingsService
import com.microstock.shared.api.time.TimeWindow
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import java.io.File

class SettingsServiceIT : PostgresIntegrationTest() {
    @Autowired lateinit var settings: SettingsService

    @Autowired lateinit var jdbc: JdbcClient

    private val admin = AuthenticatedUser(UserId.new(), setOf(Role.ADMIN))
    private val ops = AuthenticatedUser(UserId.new(), setOf(Role.OPS))

    @Test
    fun `seeds the handover's starting values in paise and basis points`() {
        assertThat(settings.money(SettingKey.PLAN_FULFIL_MONTHLY_FEE)).isEqualTo(Money.ofRupees(7500))
        assertThat(settings.percent(SettingKey.PLAN_FULFIL_COMMISSION_PCT)).isEqualTo(BasisPoints.ofPercent(9))
        assertThat(settings.money(SettingKey.FEES_DELIVERY_PER_ORDER)).isEqualTo(Money.ofRupees(59))
        assertThat(settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW)).isEqualTo(TimeWindow.parse("18:00-21:00"))
        assertThat(settings.number(SettingKey.SHELF_LIFE_MIN_DAYS_AT_DISPATCH)).isEqualTo(45)
        assertThat(settings.percent(SettingKey.TDS_STOCKIST_COMMISSION_PCT)).isEqualTo(BasisPoints.ofPercent(2))
    }

    @Test
    fun `seeds a row for every setting key the code knows`() {
        val seededKeys = jdbc.sql("SELECT key FROM settings WHERE city_id IS NULL").query(String::class.java).set()
        assertThat(seededKeys).containsExactlyInAnyOrderElementsOf(SettingKey.entries.map { it.key })
    }

    @Test
    fun `knows every key listed in the handover's Business settings table`() {
        val handover = File("../../docs/handover.md").readText()
        val table = handover.substringAfter("## Business settings").substringBefore("## Module 1")
        val keys = Regex("^\\| `([a-zA-Z.]+)` \\|", RegexOption.MULTILINE).findAll(table).map { it.groupValues[1] }.toList()
        assertThat(keys).hasSize(26)
        assertThat(SettingKey.entries.map { it.key }).containsAll(keys)
    }

    @Test
    fun `leaves open decisions unset so their features stay off (ORD-07, OPS-02)`() {
        assertThat(settings.moneyOrNull(SettingKey.SUPPORT_AUTO_RESHIP_LIMIT)).isNull()
        assertThat(settings.moneyOrNull(SettingKey.OPS_WRITE_OFF_APPROVAL_LIMIT)).isNull()
        assertThatThrownBy { settings.money(SettingKey.SUPPORT_AUTO_RESHIP_LIMIT) }.isInstanceOf(SettingNotSetException::class.java)
    }

    @Test
    fun `refuses to read a percentage as money`() {
        assertThatThrownBy { settings.money(SettingKey.CARRIER_MAX_SHARE_PCT) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `a city's own value wins over the global value`() {
        val city = CityId.new()
        settings.update(SettingKey.DELIVERY_SAME_DAY_WINDOW, city, "17:00-20:00", "Earlier window for this city", admin)
        assertThat(settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW, city)).isEqualTo(TimeWindow.parse("17:00-20:00"))
        assertThat(settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW)).isEqualTo(TimeWindow.parse("18:00-21:00"))

        settings.update(SettingKey.DELIVERY_SAME_DAY_WINDOW, city, null, "Back to the default", admin)
        assertThat(settings.timeWindow(SettingKey.DELIVERY_SAME_DAY_WINDOW, city)).isEqualTo(TimeWindow.parse("18:00-21:00"))
    }

    @Test
    fun `only an admin may change a setting (OPS-02)`() {
        assertThatThrownBy { settings.update(SettingKey.DELIVERY_EXPRESS_FEE, null, "8900", "Cheaper express", ops) }
            .isInstanceOfSatisfying(DomainException::class.java) { assertThat(it.code).isEqualTo(ErrorCode.FORBIDDEN) }
    }

    @Test
    fun `a settings change needs a reason (OPS-01)`() {
        assertThatThrownBy { settings.update(SettingKey.DELIVERY_EXPRESS_FEE, null, "8900", " ", admin) }
            .isInstanceOf(ValidationException::class.java)
    }

    @Test
    fun `a settings change is audited with old and new value and publishes SettingChanged (OPS-01)`() {
        val city = CityId.new()
        settings.update(SettingKey.STOCKIST_PER_ORDER_PAY, city, "1600", "Pilot pay trial", admin)

        val audit =
            jdbc
                .sql("SELECT reason, before_json::text, after_json::text, actor FROM audit_log WHERE city_id = :c")
                .param("c", city.value)
                .query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)) }
                .single()
        assertThat(audit[0]).isEqualTo("Pilot pay trial")
        assertThat(audit[1]).contains("1500")
        assertThat(audit[2]).contains("1600")
        assertThat(audit[3]).contains("admin")

        val events =
            jdbc
                .sql("SELECT count(*) FROM outbox_events WHERE event_type = 'SettingChanged' AND city_id = :c")
                .param("c", city.value)
                .query(Long::class.java)
                .single()
        assertThat(events).isEqualTo(1)
        // The cache is dropped on commit, so the new value is read immediately.
        assertThat(settings.money(SettingKey.STOCKIST_PER_ORDER_PAY, city)).isEqualTo(Money.ofRupees(16))
    }

    @Test
    fun `a snapshot keeps the values an order was priced with (ORD-05)`() {
        val city = CityId.new()
        val snapshot = settings.snapshot(listOf(SettingKey.FEES_DELIVERY_PER_ORDER, SettingKey.SUPPORT_AUTO_RESHIP_LIMIT), city)
        settings.update(SettingKey.FEES_DELIVERY_PER_ORDER, city, "6900", "Fee review", admin)
        assertThat(snapshot).containsEntry("fees.deliveryPerOrder", "5900").containsEntry("support.autoReshipLimit", null)
        assertThat(settings.money(SettingKey.FEES_DELIVERY_PER_ORDER, city)).isEqualTo(Money.ofRupees(69))
    }
}
