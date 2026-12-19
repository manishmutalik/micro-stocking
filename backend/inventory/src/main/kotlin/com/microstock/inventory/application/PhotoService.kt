// Stock photos: shelf photos at receiving, damage, transfers and (step 5) sealed packs.
// Module: inventory (module 3). Rules: INV-01 (physical moves carry a photo), STK-01 (the app uploads
// photos in the background, then refers to them by key), IDN-03.

package com.microstock.inventory.application

import com.microstock.inventory.infrastructure.PhotoStorage
import com.microstock.shared.api.auth.AuthenticatedUser
import com.microstock.shared.api.auth.Role
import com.microstock.shared.api.errors.NotFoundException
import com.microstock.shared.api.errors.ValidationException
import org.springframework.stereotype.Service
import java.util.UUID

/** The key of an uploaded photo, used in receive, transfer and pack requests. */
data class PhotoView(
    val key: String,
)

/** Uploads and reads stock photos. */
@Service
class PhotoService(
    private val storage: PhotoStorage,
    private val context: InventoryContext,
) {
    /**
     * Stores a photo taken by a stockist (or ops) and returns its key. Keys start with the owner's
     * folder so a stockist can only refer to their own photos.
     *
     * @throws ValidationException if the file is not a JPEG, PNG or WebP image, or is empty
     */
    fun upload(
        caller: AuthenticatedUser,
        contentType: String,
        bytes: ByteArray,
    ): PhotoView {
        context.requireRole(caller, Role.STOCKIST, message = "Only stockists and ops can add stock photos.")
        val extension =
            TYPES[contentType.substringBefore(';').trim()] ?: throw ValidationException("Please send a JPEG, PNG or WebP photo.")
        if (bytes.isEmpty()) throw ValidationException("The photo is empty.")
        val key = "${folder(caller)}/${UUID.randomUUID()}.$extension"
        storage.put(key, bytes)
        return PhotoView(key)
    }

    /** A photo's bytes and content type (ops, or the stockist who took it). @throws NotFoundException otherwise */
    fun read(
        caller: AuthenticatedUser,
        key: String,
    ): Pair<ByteArray, String> {
        if (!caller.hasRole(Role.OPS) && !key.startsWith(folder(caller) + "/")) throw NotFoundException("Photo", key)
        val bytes = storage.get(key) ?: throw NotFoundException("Photo", key)
        val type = TYPES.entries.firstOrNull { key.endsWith(".${it.value}") }?.key ?: "application/octet-stream"
        return bytes to type
    }

    /**
     * INV-01: checks that [key] is a stored photo the caller may attach to a movement.
     *
     * @throws ValidationException if it is missing, unknown or someone else's
     */
    fun requireAttachable(
        caller: AuthenticatedUser,
        key: String?,
        what: String,
    ): String {
        if (key.isNullOrBlank()) throw ValidationException("Please add a photo of $what.", mapOf("field" to "photoKey"))
        val ownFolder = caller.hasRole(Role.OPS) || key.startsWith(folder(caller) + "/")
        if (!ownFolder || storage.get(key) == null) {
            throw ValidationException("The photo of $what hasn't arrived yet. Please try again.", mapOf("field" to "photoKey"))
        }
        return key
    }

    private fun folder(caller: AuthenticatedUser): String = caller.stockistId?.let { "stockists/$it" } ?: "staff/${caller.userId}"

    private companion object {
        val TYPES = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp")
    }
}
