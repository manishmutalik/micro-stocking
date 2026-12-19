// The brand portal's order list. Module: orders (module 4). Rules: IDN-03, ORD-06.

package com.microstock.orders.application

import com.microstock.orders.domain.OrderStatus
import com.microstock.orders.infrastructure.JdbcOrders
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.errors.DomainException
import com.microstock.shared.api.errors.ErrorCode
import com.microstock.shared.api.ids.BrandId
import com.microstock.shared.api.ids.OrderId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * One order in the brand's list. The customer's phone shows only its last four digits.
 *
 * @property brandDeliveryFeePaise the delivery fee the brand pays under its policy (CAT-04)
 */
data class BrandOrderView(
    val id: OrderId,
    val orderNumber: String,
    val placedAt: Instant,
    val status: OrderStatus,
    val itemCount: Int,
    val totalPaise: Long,
    val brandDeliveryFeePaise: Long,
    val deliveryOption: String,
    val slotDate: LocalDate,
    val customerPhoneLast4: String,
)

/** Orders as a brand sees them. */
@Service
class BrandOrdersService(
    private val orders: JdbcOrders,
) {
    /** The newest orders of [brandId]. IDN-03: only the brand's own team (or ops). */
    @Transactional(readOnly = true)
    fun list(
        caller: AuthenticatedUser,
        brandId: BrandId,
    ): List<BrandOrderView> {
        if (!caller.canAccessBrand(brandId)) throw DomainException(ErrorCode.FORBIDDEN, "You can only see your own brand's orders.")
        return orders.forBrand(brandId, LIMIT).map { order ->
            BrandOrderView(
                order.id,
                order.id
                    .toString()
                    .takeLast(ORDER_NUMBER_DIGITS)
                    .uppercase(),
                order.placedAt,
                order.status,
                orders.lines(order.id).sumOf { it.quantity },
                order.total.paise,
                order.brandDeliveryFee.paise,
                order.deliveryOption.name,
                order.slotDate,
                orders.customerPhone(order.customerId).takeLast(PHONE_TAIL),
            )
        }
    }

    private companion object {
        const val LIMIT = 100
        const val ORDER_NUMBER_DIGITS = 6
        const val PHONE_TAIL = 4
    }
}
