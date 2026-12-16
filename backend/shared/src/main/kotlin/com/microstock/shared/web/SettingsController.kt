// REST API for Business settings, used by the ops console `settings` feature.
// Module: shared (module 0). Rules: OPS-01 (reason + audit), OPS-02 (admin only).

package com.microstock.shared.web

import com.microstock.shared.api.auth.CurrentUser
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.ids.CityId
import com.microstock.shared.api.settings.SettingKey
import com.microstock.shared.api.settings.SettingView
import com.microstock.shared.api.settings.SettingsService
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Body of `PUT /api/v1/settings/{key}`.
 *
 * @property value new raw value (paise, basis points, number or `HH:mm-HH:mm`); null to unset
 * @property cityId set to change one city's value only
 * @property reason why the value changes (OPS-01), shown in the audit trail
 */
data class UpdateSettingRequest(
    val value: String?,
    val cityId: UUID? = null,
    @field:NotBlank(message = "Please give a reason for this change.")
    val reason: String,
)

/** Lists and edits Business settings. */
@RestController
@RequestMapping("/api/v1/settings")
class SettingsController(
    private val settings: SettingsService,
) {
    /**
     * Lists every Business setting with its value (ops and admin).
     *
     * @param cityId include this city's overrides
     */
    @GetMapping
    @PreAuthorize("hasRole('OPS')")
    fun list(
        @RequestParam(required = false) cityId: UUID?,
    ): List<SettingView> = settings.list(cityId?.let(::CityId))

    /**
     * Changes one setting (admin only, OPS-02). Takes effect for new orders only (ORD-05).
     *
     * @throws NotFoundException if [key] is not a known setting
     */
    @PutMapping("/{key}")
    @PreAuthorize("hasRole('ADMIN')")
    fun update(
        @PathVariable key: String,
        @Valid @RequestBody request: UpdateSettingRequest,
    ): SettingView {
        val settingKey = SettingKey.fromKey(key) ?: throw NotFoundException("Setting", key)
        return settings.update(settingKey, request.cityId?.let(::CityId), request.value, request.reason, CurrentUser.require())
    }
}
