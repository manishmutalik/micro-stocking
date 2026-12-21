// REST API of the notifications module (module 8): the ops message log and templates, and people's own
// channel preferences. Rules: NTF-02 (every send logged), OPS-01, OPS-02.

package com.microstock.notifications.web

import com.microstock.notifications.application.NotificationAdminService
import com.microstock.notifications.application.NotificationLogView
import com.microstock.notifications.application.NotificationView
import com.microstock.notifications.application.PreferencesView
import com.microstock.notifications.application.TemplateEdit
import com.microstock.notifications.application.TemplateView
import com.microstock.notifications.domain.Audience
import com.microstock.notifications.infrastructure.NotificationFilter
import com.microstock.notifications.infrastructure.NotificationStatus
import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.ids.OrderId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Body of `PUT /notifications/templates/{id}`. */
data class TemplateEditBody(
    val subject: String? = null,
    @field:NotBlank(message = "The message text can't be empty.")
    val body: String,
    val smallPrint: String? = null,
    val active: Boolean = true,
    @field:NotBlank(message = "Please say why you are changing this message.")
    val reason: String,
)

/** Body of `PUT /notifications/preferences/me`. */
data class PreferencesBody(
    val whatsappEnabled: Boolean = true,
    val smsEnabled: Boolean = true,
    val language: String? = null,
)

/** The ops console's message log and templates (ops; template edits by admins). */
@RestController
@RequestMapping("/api/v1/notifications")
class NotificationsController(
    private val service: NotificationAdminService,
) {
    /** NTF-02: every message with its outcome, newest first, optionally filtered. */
    @GetMapping
    @PreAuthorize("hasRole('OPS')")
    fun log(
        @RequestParam(required = false) cityId: UUID?,
        @RequestParam(required = false) orderId: UUID?,
        @RequestParam(required = false) status: NotificationStatus?,
        @RequestParam(required = false) audience: Audience?,
        @RequestParam(defaultValue = "100") limit: Int,
    ): NotificationLogView =
        service.log(
            NotificationFilter(cityId?.let(::CityId), orderId?.let(::OrderId), status, audience, limit.coerceIn(1, MAX_LIMIT)),
        )

    /** The messages about one order, oldest first. */
    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasRole('OPS')")
    fun forOrder(
        @PathVariable orderId: UUID,
    ): List<NotificationView> = service.forOrder(OrderId(orderId))

    /** Queues a failed message again. */
    @PostMapping("/{id}/retry")
    @PreAuthorize("hasRole('OPS')")
    fun retry(
        @PathVariable id: UUID,
    ): NotificationView = service.retry(id, CurrentUser.require())

    /** Every template, in every language. */
    @GetMapping("/templates")
    @PreAuthorize("hasRole('OPS')")
    fun templates(): List<TemplateView> = service.templates()

    /** OPS-02: admins edit a template; OPS-01: with a reason, audited. NTF-01 is checked for customer messages. */
    @PutMapping("/templates/{id}")
    @PreAuthorize("hasRole('OPS')")
    fun updateTemplate(
        @PathVariable id: UUID,
        @Valid @RequestBody body: TemplateEditBody,
    ): TemplateView =
        service.updateTemplate(id, TemplateEdit(body.subject, body.body, body.smallPrint, body.active, body.reason), CurrentUser.require())

    /** The caller's own channel and language choices (brand team members and stockists). */
    @GetMapping("/preferences/me")
    @PreAuthorize("hasAnyRole('BRAND_USER', 'STOCKIST')")
    fun myPreferences(): PreferencesView = service.myPreferences(CurrentUser.require())

    /** Saves the caller's own choices. At least one of WhatsApp and SMS stays on. */
    @PutMapping("/preferences/me")
    @PreAuthorize("hasAnyRole('BRAND_USER', 'STOCKIST')")
    fun savePreferences(
        @RequestBody body: PreferencesBody,
    ): PreferencesView =
        service.savePreferences(CurrentUser.require(), PreferencesView(body.whatsappEnabled, body.smsEnabled, body.language))

    private companion object {
        const val MAX_LIMIT = 500
    }
}
