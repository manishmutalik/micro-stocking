package com.microstock.delivery.domain

import com.microstock.delivery.infrastructure.FakeCarrierAdapter
import com.microstock.delivery.infrastructure.FakeCarrierProperties
import com.microstock.delivery.infrastructure.PorterManualAdapter
import com.microstock.shared.api.geo.GeoPoint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

class DeliveryRulesTest {
    @Test
    fun `DLV-02 every delivery needs a photo and large drops also need the OTP`() {
        assertThat(ProofRules.missingProof(null, true, 10_000, 200_000)).contains("photo")
        assertThat(ProofRules.missingProof("p.jpg", false, 10_000, 200_000)).isNull()
        assertThat(ProofRules.missingProof("p.jpg", false, 250_000, 200_000)).contains("OTP")
        assertThat(ProofRules.missingProof("p.jpg", true, 250_000, 200_000)).isNull()
    }

    @Test
    fun `DLV-04 each failure cause names who pays`() {
        assertThat(FailureCause.CUSTOMER_UNAVAILABLE.payer).isEqualTo(Payer.CUSTOMER)
        assertThat(FailureCause.CARRIER_DAMAGE.payer).isEqualTo(Payer.CARRIER)
        assertThat(FailureCause.PACKING_ERROR.payer).isEqualTo(Payer.NETWORK)
        assertThat(FailureCause.UNKNOWN.payer).isEqualTo(Payer.TO_BE_DECIDED)
    }

    @Test
    fun `DLV-01 a refused booking falls back to the next carrier`() {
        val mapper = JsonMapper.builder().build()
        val refusing = FakeCarrierAdapter(FakeCarrierProperties(refuseBookings = true), mapper)
        val working = FakeCarrierAdapter(FakeCarrierProperties(), mapper)
        val request = TripRequest("T-1", GeoPoint(18.56, 73.78), listOf(GeoPoint(18.57, 73.79)), Instant.EPOCH, "k1")
        val (booked, failures) = BookingAttempts.bookFirst(listOf(refusing, working)) { request }
        assertThat(booked!!.first).isSameAs(working)
        assertThat(failures.map { it.first }).containsExactly("fake")

        val (none, allFailed) = BookingAttempts.bookFirst(listOf(PorterManualAdapter())) { request }
        assertThat(none).isNull()
        assertThat(allFailed).hasSize(1)
    }
}
