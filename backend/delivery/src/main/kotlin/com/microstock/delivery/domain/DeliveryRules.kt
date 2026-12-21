// Delivery rules as pure functions. Module: delivery (module 6). Rules: DLV-01, DLV-02, DLV-04.

package com.microstock.delivery.domain

/** DLV-04: why a delivery failed. Each cause decides who pays. */
enum class FailureCause(
    val label: String,
    val payer: Payer,
) {
    CUSTOMER_UNAVAILABLE("Customer not available", Payer.CUSTOMER),
    WRONG_ADDRESS("Wrong address", Payer.CUSTOMER),
    REFUSED("Refused by the customer", Payer.CUSTOMER),
    CARRIER_DAMAGE("Damaged by the carrier", Payer.CARRIER),
    CARRIER_LOSS("Lost by the carrier", Payer.CARRIER),
    PACKING_ERROR("Stockist packing error", Payer.NETWORK),
    UNKNOWN("Cause not known yet", Payer.TO_BE_DECIDED),
}

/**
 * DLV-04: who bears a failed delivery's cost.
 *
 * `CUSTOMER`: the customer pays a re-delivery fee, unless the brand's policy covers it (shown to ops as
 * "customer or brand policy"); refused orders are the customer's under prepaid terms. `CARRIER`: claim
 * from the carrier. `NETWORK`: the network pays, and it counts against the stockist's accuracy.
 */
enum class Payer { CUSTOMER, BRAND_POLICY, CARRIER, NETWORK, TO_BE_DECIDED }

/** DLV-02 as a pure function. */
object ProofRules {
    /**
     * DLV-02: every delivery needs the rider's photo; a drop worth more than [otpRequiredAbovePaise]
     * (`delivery.otpRequiredAbove`) also needs the customer's OTP.
     *
     * @return null when the proof is complete, else what is missing in plain words
     */
    fun missingProof(
        photoUrl: String?,
        otpVerified: Boolean,
        dropValuePaise: Long,
        otpRequiredAbovePaise: Long,
    ): String? =
        when {
            photoUrl.isNullOrBlank() -> "The rider's delivery photo is missing."
            dropValuePaise > otpRequiredAbovePaise && !otpVerified -> "The customer's OTP was not checked for an order above the OTP limit."
            else -> null
        }
}

/** DLV-01: booking with the first carrier that accepts, as a pure loop over adapters. */
object BookingAttempts {
    /**
     * Tries [candidates] in order (cheapest first under the DSP-06 cap) and returns the first booking,
     * with the failures before it. A carrier that throws [CarrierBookingException] is skipped.
     */
    fun bookFirst(
        candidates: List<CarrierAdapter>,
        request: (CarrierAdapter) -> TripRequest,
    ): Pair<Pair<CarrierAdapter, CarrierBookingResult>?, List<Pair<String, String>>> {
        val failures = mutableListOf<Pair<String, String>>()
        for (adapter in candidates) {
            try {
                return (adapter to adapter.book(request(adapter))) to failures
            } catch (e: CarrierBookingException) {
                failures += adapter.code to (e.message ?: "Booking refused")
            }
        }
        return null to failures
    }
}
