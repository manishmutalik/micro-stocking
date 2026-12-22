// Customers, addresses, orders, order lines, status history and issues. Module: orders (module 4).
// Rules: ORD-05 (applied fees and settings stored on the order), ORD-06 (customers per brand).

package com.microstock.orders.infrastructure

import com.microstock.orders.domain.DeliveryOption
import com.microstock.orders.domain.OrderStatus
import com.microstock.shared.api.ids.AreaId
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.CartId
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.CustomerId
import com.microstock.shared.api.ids.OrderId
import com.microstock.shared.api.ids.SkuId
import com.microstock.shared.api.ids.UserId
import com.microstock.shared.api.money.Money
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** A brand's customer (ORD-06). */
data class CustomerRow(
    val id: CustomerId,
    val cityId: CityId,
    val brandId: BrandId,
    val userId: UserId?,
    val phone: String,
)

/** A delivery address with its map location. */
data class AddressRow(
    val id: UUID,
    val flat: String,
    val building: String,
    val landmark: String?,
    val latitude: Double,
    val longitude: Double,
    val areaId: AreaId,
)

/** An order row. Money is frozen when the order is placed (ORD-05). */
data class OrderRow(
    val id: OrderId,
    val cityId: CityId,
    val brandId: BrandId,
    val cartId: CartId?,
    val customerId: CustomerId,
    val addressId: UUID,
    val areaId: AreaId,
    val deliveryOption: DeliveryOption,
    val slotDate: LocalDate,
    val windowStart: LocalTime,
    val windowEnd: LocalTime,
    val status: OrderStatus,
    val items: Money,
    val customerDeliveryFee: Money,
    val brandDeliveryFee: Money,
    val expressFee: Money,
    val total: Money,
    val appliedSettings: Map<String, String?>,
    val deliveryFeePolicy: String,
    val trackingToken: String,
    val instructions: String?,
    val placedAt: Instant,
    val channel: String = "STOREFRONT",
    val externalRef: String? = null,
)

/** A line of an order, priced when placed. */
data class OrderLineRow(
    val skuId: SkuId,
    val name: String,
    val packSize: String,
    val unitPrice: Money,
    val quantity: Int,
) {
    /** Unit price times quantity. */
    val total: Money get() = unitPrice * quantity
}

/** One status change. */
data class StatusEntry(
    val status: OrderStatus,
    val note: String?,
    val at: Instant,
)

/** A reported issue. */
data class IssueRow(
    val id: UUID,
    val kind: String,
    val note: String?,
    val resolution: String,
    val createdAt: Instant,
)

/** Orders storage. */
@Repository
@Suppress("TooManyFunctions") // one repository for the order aggregate and its child tables
class JdbcOrders(
    private val jdbc: JdbcClient,
    private val objectMapper: ObjectMapper,
) {
    /** The brand's customer for [userId], created on first order (ORD-06). */
    fun findOrCreateCustomer(
        brandId: BrandId,
        cityId: CityId,
        userId: UserId,
        phone: String,
    ): CustomerRow {
        jdbc
            .sql(
                """
                INSERT INTO customers (id, city_id, brand_id, user_id, phone) VALUES (:id, :cityId, :brandId, :userId, :phone)
                ON CONFLICT (brand_id, user_id) DO UPDATE SET phone = excluded.phone
                """.trimIndent(),
            ).param("id", CustomerId.new().value)
            .param("cityId", cityId.value)
            .param("brandId", brandId.value)
            .param("userId", userId.value)
            .param("phone", phone)
            .update()
        return jdbc
            .sql("SELECT * FROM customers WHERE brand_id = :brandId AND user_id = :userId")
            .param("brandId", brandId.value)
            .param("userId", userId.value)
            .query { rs, _ -> customerRow(rs) }
            .single()
    }

    /**
     * The brand's customer known by an outside reference (a Shopify customer, who never signs in here),
     * created on first order and given the latest phone and name (ORD-06, SHP-02).
     */
    fun findOrCreateExternalCustomer(
        brandId: BrandId,
        cityId: CityId,
        externalRef: String,
        phone: String,
        name: String?,
    ): CustomerRow {
        jdbc
            .sql(
                """
                INSERT INTO customers (id, city_id, brand_id, external_ref, phone, name)
                VALUES (:id, :cityId, :brandId, :ref, :phone, :name)
                ON CONFLICT (brand_id, external_ref) WHERE external_ref IS NOT NULL
                DO UPDATE SET phone = excluded.phone, name = COALESCE(excluded.name, customers.name)
                """.trimIndent(),
            ).param("id", CustomerId.new().value)
            .param("cityId", cityId.value)
            .param("brandId", brandId.value)
            .param("ref", externalRef)
            .param("phone", phone)
            .param("name", name)
            .update()
        return jdbc
            .sql("SELECT * FROM customers WHERE brand_id = :brandId AND external_ref = :ref")
            .param("brandId", brandId.value)
            .param("ref", externalRef)
            .query { rs, _ -> customerRow(rs) }
            .single()
    }

    private fun customerRow(rs: ResultSet) =
        CustomerRow(
            CustomerId(rs.getObject("id", UUID::class.java)),
            CityId(rs.getObject("city_id", UUID::class.java)),
            BrandId(rs.getObject("brand_id", UUID::class.java)),
            rs.getObject("user_id", UUID::class.java)?.let(::UserId),
            rs.getString("phone"),
        )

    /** Saves a new address for [customer]. */
    fun insertAddress(
        customer: CustomerRow,
        address: AddressRow,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO customer_addresses (id, city_id, brand_id, customer_id, flat, building, landmark, location, area_id)
                VALUES (:id, :cityId, :brandId, :customerId, :flat, :building, :landmark,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography, :areaId)
                """.trimIndent(),
            ).param("id", address.id)
            .param("cityId", customer.cityId.value)
            .param("brandId", customer.brandId.value)
            .param("customerId", customer.id.value)
            .param("flat", address.flat)
            .param("building", address.building)
            .param("landmark", address.landmark)
            .param("lng", address.longitude)
            .param("lat", address.latitude)
            .param("areaId", address.areaId.value)
            .update()
    }

    /** The customer's most recent address, for the returning-customer checkout (design S3). */
    fun latestAddress(customerId: CustomerId): AddressRow? =
        jdbc
            .sql(
                "SELECT *, ST_Y(location::geometry) AS lat, ST_X(location::geometry) AS lng FROM customer_addresses " +
                    "WHERE customer_id = :id ORDER BY created_at DESC LIMIT 1",
            ).param("id", customerId.value)
            .query { rs, _ -> address(rs) }
            .optional()
            .orElse(null)

    /** One address. */
    fun address(id: UUID): AddressRow =
        jdbc
            .sql("SELECT *, ST_Y(location::geometry) AS lat, ST_X(location::geometry) AS lng FROM customer_addresses WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> address(rs) }
            .single()

    /** The brand's customer for [userId], or null. */
    fun customer(
        brandId: BrandId,
        userId: UserId,
    ): CustomerId? =
        jdbc
            .sql("SELECT id FROM customers WHERE brand_id = :brandId AND user_id = :userId")
            .param("brandId", brandId.value)
            .param("userId", userId.value)
            .query { rs, _ -> CustomerId(rs.getObject("id", UUID::class.java)) }
            .optional()
            .orElse(null)

    /** The phone of a customer. */
    fun customerPhone(id: CustomerId): String =
        jdbc
            .sql("SELECT phone FROM customers WHERE id = :id")
            .param("id", id.value)
            .query(String::class.java)
            .single()

    /** The phone and (optional) name of a customer, for their order messages. */
    fun customerContact(id: CustomerId): Pair<String, String?> =
        jdbc
            .sql("SELECT phone, name FROM customers WHERE id = :id")
            .param("id", id.value)
            .query { rs, _ -> rs.getString("phone") to rs.getString("name") }
            .single()

    /** Inserts an order with its lines and its first status entry. */
    fun insert(
        order: OrderRow,
        lines: List<OrderLineRow>,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO orders (id, city_id, brand_id, channel, cart_id, customer_id, address_id, area_id,
                    delivery_option, slot_date, window_start, window_end, status, items_paise,
                    customer_delivery_fee_paise, brand_delivery_fee_paise, express_fee_paise, total_paise, applied_settings,
                    delivery_fee_policy, tracking_token, instructions, placed_at, external_ref)
                VALUES (:id, :cityId, :brandId, :channel, :cartId, :customerId, :addressId, :areaId,
                    :option, :slotDate, :windowStart, :windowEnd, :status, :items,
                    :customerFee, :brandFee, :expressFee, :total, CAST(:settings AS jsonb),
                    :policy, :token, :instructions, :placedAt, :externalRef)
                """.trimIndent(),
            ).params(orderParams(order))
            .update()
        lines.forEachIndexed { index, line -> insertLine(order, line, index) }
        addHistory(order.id, order.cityId, order.status, null)
    }

    private fun orderParams(order: OrderRow): Map<String, Any?> =
        mapOf(
            "id" to order.id.value,
            "cityId" to order.cityId.value,
            "brandId" to order.brandId.value,
            "cartId" to order.cartId?.value,
            "customerId" to order.customerId.value,
            "addressId" to order.addressId,
            "areaId" to order.areaId.value,
            "option" to order.deliveryOption.name,
            "slotDate" to order.slotDate,
            "windowStart" to order.windowStart,
            "windowEnd" to order.windowEnd,
            "status" to order.status.name,
            "items" to order.items.paise,
            "customerFee" to order.customerDeliveryFee.paise,
            "brandFee" to order.brandDeliveryFee.paise,
            "expressFee" to order.expressFee.paise,
            "total" to order.total.paise,
            "settings" to objectMapper.writeValueAsString(order.appliedSettings),
            "policy" to order.deliveryFeePolicy,
            "token" to order.trackingToken,
            "instructions" to order.instructions,
            "placedAt" to java.sql.Timestamp.from(order.placedAt),
            "channel" to order.channel,
            "externalRef" to order.externalRef,
        )

    private fun insertLine(
        order: OrderRow,
        line: OrderLineRow,
        position: Int,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO order_lines (id, city_id, order_id, sku_id, name, pack_size, unit_price_paise, quantity,
                    line_total_paise, position)
                VALUES (:id, :cityId, :orderId, :skuId, :name, :packSize, :unit, :quantity, :total, :position)
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("cityId", order.cityId.value)
            .param("orderId", order.id.value)
            .param("skuId", line.skuId.value)
            .param("name", line.name)
            .param("packSize", line.packSize)
            .param("unit", line.unitPrice.paise)
            .param("quantity", line.quantity)
            .param("total", line.total.paise)
            .param("position", position)
            .update()
    }

    /** One order, locked for update when [lock] is true, or null. */
    fun find(
        id: OrderId,
        lock: Boolean = false,
    ): OrderRow? =
        jdbc
            .sql("SELECT * FROM orders WHERE id = :id" + if (lock) " FOR UPDATE" else "")
            .param("id", id.value)
            .query { rs, _ -> order(rs) }
            .optional()
            .orElse(null)

    /** The brand's order imported from the outside order [externalRef], or null (SHP-01). */
    fun findByExternalRef(
        brandId: BrandId,
        externalRef: String,
    ): OrderRow? =
        jdbc
            .sql("SELECT * FROM orders WHERE brand_id = :brandId AND external_ref = :ref")
            .param("brandId", brandId.value)
            .param("ref", externalRef)
            .query { rs, _ -> order(rs) }
            .optional()
            .orElse(null)

    /** The order behind a tracking link, or null. */
    fun findByToken(token: String): OrderRow? =
        jdbc
            .sql("SELECT * FROM orders WHERE tracking_token = :token")
            .param("token", token)
            .query { rs, _ -> order(rs) }
            .optional()
            .orElse(null)

    /** The order created from [cartId], or null. */
    fun findByCart(cartId: CartId): OrderRow? =
        jdbc
            .sql("SELECT * FROM orders WHERE cart_id = :id")
            .param("id", cartId.value)
            .query { rs, _ -> order(rs) }
            .optional()
            .orElse(null)

    /** A brand's orders, newest first (IDN-03: only this brand's). */
    fun forBrand(
        brandId: BrandId,
        limit: Int,
    ): List<OrderRow> =
        jdbc
            .sql("SELECT * FROM orders WHERE brand_id = :id ORDER BY placed_at DESC LIMIT :limit")
            .param("id", brandId.value)
            .param("limit", limit)
            .query { rs, _ -> order(rs) }
            .list()

    /** When the order was first delivered, or null if it never was. */
    fun deliveredAt(id: OrderId): Instant? = history(id).firstOrNull { it.status == OrderStatus.DELIVERED }?.at

    /** A brand's orders first delivered from [from] to [until] (exclusive), oldest first, with that time (PAY-04). */
    fun deliveredBetween(
        brandId: BrandId,
        from: Instant,
        until: Instant,
    ): List<Pair<OrderRow, Instant>> =
        jdbc
            .sql(
                """
                SELECT o.*, d.delivered_at FROM orders o
                JOIN LATERAL (SELECT min(h.at) AS delivered_at FROM order_status_history h
                              WHERE h.order_id = o.id AND h.status = 'DELIVERED') d ON true
                WHERE o.brand_id = :brandId AND d.delivered_at >= :from AND d.delivered_at < :until
                ORDER BY d.delivered_at, o.id
                """.trimIndent(),
            ).param("brandId", brandId.value)
            .param("from", java.sql.Timestamp.from(from))
            .param("until", java.sql.Timestamp.from(until))
            .query { rs, _ -> order(rs) to rs.getTimestamp("delivered_at").toInstant() }
            .list()

    /** Lines of an order, in order. */
    fun lines(id: OrderId): List<OrderLineRow> =
        jdbc
            .sql("SELECT * FROM order_lines WHERE order_id = :id ORDER BY position")
            .param("id", id.value)
            .query { rs, _ ->
                OrderLineRow(
                    SkuId(rs.getObject("sku_id", UUID::class.java)),
                    rs.getString("name"),
                    rs.getString("pack_size"),
                    Money(rs.getLong("unit_price_paise")),
                    rs.getInt("quantity"),
                )
            }.list()

    /** Moves the order to [status] and records it in the history. */
    fun updateStatus(
        order: OrderRow,
        status: OrderStatus,
        note: String?,
    ) {
        jdbc
            .sql(
                """
                UPDATE orders SET status = :status, updated_at = now(),
                    paid_at = CASE WHEN :status = 'PAID' THEN now() ELSE paid_at END
                WHERE id = :id
                """.trimIndent(),
            ).param("id", order.id.value)
            .param("status", status.name)
            .update()
        addHistory(order.id, order.cityId, status, note)
    }

    /** Moves the delivery to another day's window. */
    fun reschedule(
        order: OrderRow,
        date: LocalDate,
    ) {
        jdbc
            .sql(
                "UPDATE orders SET slot_date = :date, updated_at = now() WHERE id = :id",
            ).param("id", order.id.value)
            .param("date", date)
            .update()
    }

    /** Saves delivery instructions. */
    fun setInstructions(
        id: OrderId,
        text: String?,
    ) {
        jdbc
            .sql(
                "UPDATE orders SET instructions = :text, updated_at = now() WHERE id = :id",
            ).param("id", id.value)
            .param("text", text)
            .update()
    }

    /** The status history, oldest first. */
    fun history(id: OrderId): List<StatusEntry> =
        jdbc
            .sql("SELECT status, note, at FROM order_status_history WHERE order_id = :id ORDER BY at, id")
            .param("id", id.value)
            .query {
                rs,
                _,
                ->
                StatusEntry(OrderStatus.valueOf(rs.getString("status")), rs.getString("note"), rs.getTimestamp("at").toInstant())
            }.list()

    /** Adds a history entry without changing the status (e.g. a reschedule note). */
    fun addHistory(
        id: OrderId,
        cityId: CityId,
        status: OrderStatus,
        note: String?,
    ) {
        jdbc
            .sql("INSERT INTO order_status_history (id, city_id, order_id, status, note) VALUES (:id, :cityId, :orderId, :status, :note)")
            .param("id", UUID.randomUUID())
            .param("cityId", cityId.value)
            .param("orderId", id.value)
            .param("status", status.name)
            .param("note", note)
            .update()
    }

    /** Records an issue. */
    @Suppress("LongParameterList")
    fun insertIssue(
        order: OrderRow,
        kind: String,
        note: String?,
        photo: ByteArray?,
        photoType: String?,
        resolution: String,
    ): IssueRow {
        val id = UUID.randomUUID()
        jdbc
            .sql(
                """
                INSERT INTO order_issues (id, city_id, order_id, kind, note, photo, photo_content_type, resolution)
                VALUES (:id, :cityId, :orderId, :kind, :note, :photo, :photoType, :resolution)
                """.trimIndent(),
            ).param("id", id)
            .param("cityId", order.cityId.value)
            .param("orderId", order.id.value)
            .param("kind", kind)
            .param("note", note)
            .param("photo", photo)
            .param("photoType", photoType)
            .param("resolution", resolution)
            .update()
        return IssueRow(id, kind, note, resolution, Instant.now())
    }

    /** Issues reported on an order. */
    fun issues(id: OrderId): List<IssueRow> =
        jdbc
            .sql("SELECT id, kind, note, resolution, created_at FROM order_issues WHERE order_id = :id ORDER BY created_at")
            .param("id", id.value)
            .query { rs, _ ->
                IssueRow(
                    rs.getObject("id", UUID::class.java),
                    rs.getString("kind"),
                    rs.getString("note"),
                    rs.getString("resolution"),
                    rs.getTimestamp("created_at").toInstant(),
                )
            }.list()

    private fun address(rs: ResultSet) =
        AddressRow(
            rs.getObject("id", UUID::class.java),
            rs.getString("flat"),
            rs.getString("building"),
            rs.getString("landmark"),
            rs.getDouble("lat"),
            rs.getDouble("lng"),
            AreaId(rs.getObject("area_id", UUID::class.java)),
        )

    @Suppress("UNCHECKED_CAST")
    private fun order(rs: ResultSet) =
        OrderRow(
            id = OrderId(rs.getObject("id", UUID::class.java)),
            cityId = CityId(rs.getObject("city_id", UUID::class.java)),
            brandId = BrandId(rs.getObject("brand_id", UUID::class.java)),
            cartId = rs.getObject("cart_id", UUID::class.java)?.let(::CartId),
            customerId = CustomerId(rs.getObject("customer_id", UUID::class.java)),
            addressId = rs.getObject("address_id", UUID::class.java),
            areaId = AreaId(rs.getObject("area_id", UUID::class.java)),
            deliveryOption = DeliveryOption.valueOf(rs.getString("delivery_option")),
            slotDate = rs.getObject("slot_date", LocalDate::class.java),
            windowStart = rs.getObject("window_start", LocalTime::class.java),
            windowEnd = rs.getObject("window_end", LocalTime::class.java),
            status = OrderStatus.valueOf(rs.getString("status")),
            items = Money(rs.getLong("items_paise")),
            customerDeliveryFee = Money(rs.getLong("customer_delivery_fee_paise")),
            brandDeliveryFee = Money(rs.getLong("brand_delivery_fee_paise")),
            expressFee = Money(rs.getLong("express_fee_paise")),
            total = Money(rs.getLong("total_paise")),
            appliedSettings = objectMapper.readValue(rs.getString("applied_settings"), Map::class.java) as Map<String, String?>,
            deliveryFeePolicy = rs.getString("delivery_fee_policy"),
            trackingToken = rs.getString("tracking_token"),
            instructions = rs.getString("instructions"),
            placedAt = rs.getTimestamp("placed_at").toInstant(),
            channel = rs.getString("channel"),
            externalRef = rs.getString("external_ref"),
        )
}
