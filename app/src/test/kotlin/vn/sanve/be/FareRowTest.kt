package vn.sanve.be

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.sanve.be.core.Flight

class FareRowTest {
    private val date = LocalDate.of(2027, 1, 30)
    private val threshold = 4_500_000L
    private val checkedAt = 1_798_446_443_508
    private val conditions = WatchConditions(threshold, intervalMinutes = 15, firstDate = date, lastDate = date)

    private fun flight(price: Long) = Flight(date, "06:15", "08:05", "VietJet Air", price)

    private fun row(vararg flights: Flight?, now: Long = checkedAt): FareRow {
        val records = flights.mapIndexed { index, flight -> PriceRecord(checkedAt + index, flight) }
        return fareRow(DateHistory(date, records, records.last().checkedAt), conditions, now)
    }

    @Test
    fun `a fare below the threshold is a bargain`() {
        val flight = flight(threshold - 1_000)
        val detail = "${flight.departure} ${flight.airline}\nDưới ngưỡng ${formatPrice(threshold - flight.price)}"
        assertEquals(FareRow(formatPrice(flight.price), detail, hasFare = true, isBargain = true), row(flight))
    }

    @Test
    fun `a fare not read for long is no bargain any more`() {
        val flight = flight(threshold - 1_000)
        val lastMoment = checkedAt + conditions.longestGapMs
        val detail = "${flight.departure} ${flight.airline}\nGiá cũ, đọc lúc ${formatTime(checkedAt)}"
        assertTrue(row(flight, now = lastMoment).isBargain)
        assertEquals(FareRow(formatPrice(flight.price), detail, hasFare = true, isBargain = false), row(flight, now = lastMoment + 1))
    }

    @Test
    fun `a fare above the threshold is not a bargain`() {
        val flight = flight(threshold + 1_000)
        val detail = "${flight.departure} ${flight.airline}\nTrên ngưỡng ${formatPrice(flight.price - threshold)}"
        assertEquals(FareRow(formatPrice(flight.price), detail, hasFare = true, isBargain = false), row(flight))
    }

    @Test
    fun `a fare at the threshold is not a bargain`() {
        val flight = flight(threshold)
        val detail = "${flight.departure} ${flight.airline}\nBằng ngưỡng"
        assertEquals(FareRow(formatPrice(flight.price), detail, hasFare = true, isBargain = false), row(flight))
    }

    @Test
    fun `a sold out date tells the lowest fare seen`() {
        val lowest = flight(threshold - 1_000)
        val detail = "Từng có ${formatPrice(lowest.price)}, ${formatTime(checkedAt)}"
        assertEquals(FareRow("Hết vé", detail, hasFare = false, isBargain = false), row(lowest, flight(threshold), null))
    }

    @Test
    fun `dates without fares or checks are told apart`() {
        assertEquals("Chưa có vé", row(null).fare)
        assertEquals("Chưa kiểm tra", fareRow(null, conditions, checkedAt).fare)
    }

    @Test
    fun `weekdays are named the Vietnamese way`() {
        val saturday = date
        assertEquals("Thứ 7", weekday(saturday))
        assertEquals("Chủ nhật", weekday(saturday.plusDays(1)))
        assertEquals("Thứ 2", weekday(saturday.plusDays(2)))
    }
}
