// What the apps see of inbound notes. Module: inventory (module 3).
// Views use plain UUIDs so a stored idempotent result can be read back exactly (ADR 0007).

package com.microstock.inventory.application

import com.microstock.inventory.infrastructure.CartonStatus
import com.microstock.inventory.infrastructure.NoteStatus
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * An inbound note with its cartons.
 *
 * @property minExpiryToReceive INV-02: cartons expiring before this date are refused if received today
 * @property brandName shown to the stockist ("From Millet Mornings")
 */
data class InboundNoteView(
    val id: UUID,
    val brandId: UUID,
    val brandName: String,
    val stockistId: UUID,
    val stockistName: String,
    val areaName: String?,
    val status: NoteStatus,
    val createdAt: Instant,
    val receivedAt: Instant?,
    val minExpiryToReceive: LocalDate,
    val totalUnits: Int,
    val cartons: List<CartonView>,
)

/**
 * One labelled carton. [labelCode] is printed as a QR code and as text on the carton.
 *
 * @property issue plain-language note of what went wrong at receiving, if anything
 */
data class CartonView(
    val id: UUID,
    val labelCode: String,
    val position: Int,
    val skuId: UUID,
    val skuName: String,
    val packSize: String,
    val barcode: String,
    val expectedUnits: Int,
    val batchNumber: String,
    val expiryDate: LocalDate,
    val status: CartonStatus,
    val receivedUnits: Int?,
    val damagedUnits: Int?,
    val receivedBatch: String?,
    val receivedExpiry: LocalDate?,
    val issue: String?,
)

/** One SKU line of a plan: [units] packed in cartons of [unitsPerCarton], all of one batch. */
data class PlanLine(
    val skuId: UUID,
    val units: Int,
    val unitsPerCarton: Int,
    val batchNumber: String,
    val expiryDate: LocalDate,
)

/** A plan to send stock to one stockist. */
data class PlanInboundInput(
    val brandId: UUID,
    val stockistId: UUID,
    val lines: List<PlanLine>,
)

/**
 * What the stockist found in one scanned carton. [batchNumber] and [expiryDate] are only sent when
 * they differ from the label (the stockist corrected them).
 */
data class CartonReceipt(
    val labelCode: String,
    val receivedUnits: Int,
    val damagedUnits: Int = 0,
    val batchNumber: String? = null,
    val expiryDate: LocalDate? = null,
)

/** Everything recorded at receiving; cartons not listed are marked missing. */
data class ReceiveInput(
    val cartons: List<CartonReceipt>,
    val photoKey: String?,
)

/** A suggested number of units for one stockist. */
data class SplitSuggestion(
    val stockistId: UUID,
    val stockistName: String,
    val areaId: UUID,
    val areaName: String?,
    val currentUnits: Int,
    val suggestedUnits: Int,
)
