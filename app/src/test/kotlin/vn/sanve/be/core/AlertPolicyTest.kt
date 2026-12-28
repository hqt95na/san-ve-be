package vn.sanve.be.core

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertPolicyTest {
    private val threshold = 4_500_000L
    private val cheapest = Flight(LocalDate.of(2027, 1, 29), "05:35", "07:15", "VietJet Air", threshold - 1)

    @Test
    fun `alerts only below the threshold`() {
        assertTrue(AlertPolicy.shouldAlert(cheapest, threshold, notifiedPrice = null))
        assertFalse(AlertPolicy.shouldAlert(cheapest.copy(price = threshold), threshold, notifiedPrice = null))
    }

    @Test
    fun `does not repeat the same or a higher price`() {
        assertFalse(AlertPolicy.shouldAlert(cheapest, threshold, notifiedPrice = cheapest.price))
        assertFalse(AlertPolicy.shouldAlert(cheapest, threshold, notifiedPrice = cheapest.price - 1))
    }

    @Test
    fun `alerts again when the price drops further`() {
        assertTrue(AlertPolicy.shouldAlert(cheapest, threshold, notifiedPrice = cheapest.price + 1))
    }

    @Test
    fun `a price above the threshold is not alerted even when it dropped`() {
        val expensive = cheapest.copy(price = threshold + 1)

        assertFalse(AlertPolicy.shouldAlert(expensive, threshold, notifiedPrice = expensive.price + 1))
    }
}
