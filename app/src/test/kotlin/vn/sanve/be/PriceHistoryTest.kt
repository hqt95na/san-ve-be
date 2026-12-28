package vn.sanve.be

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.sanve.be.core.Flight
import vn.sanve.be.core.Trip

class PriceHistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val date = LocalDate.of(2027, 1, 29)
    private val nextDate = date.plusDays(1)
    private val flight = Flight(date, "06:15", "08:05", "VietJet Air", 3_627_181)
    private val hour = 3_600_000L
    private val longestGap = hour + 1
    private val start = LocalDateTime.of(2026, 12, 28, 15, 4).atZone(VIETNAM).toInstant().toEpochMilli()
    private lateinit var history: PriceHistory
    private lateinit var file: File

    @Before
    fun setUp() {
        history = PriceHistory(folder.root)
        file = File(folder.root, PriceHistory.CHANGES_FILE)
    }

    private fun record(date: LocalDate, cheapest: Flight?, checkedAt: Long) =
        history.record(date, cheapest, checkedAt, longestGap)

    private fun saved() = PriceHistory(folder.root).dates()

    private fun readings() = saved().single().records.map { it.checkedAt to it.flight }

    @Test
    fun `records survive a round trip, sorted by flight date`() {
        val nextFlight = flight.copy(date = nextDate, airline = "Sun PhuQuoc Airways")
        record(nextDate, nextFlight, start)
        record(date, null, start)
        record(date, flight, start + hour)

        assertEquals(
            listOf(
                DateHistory(date, listOf(PriceRecord(start, null), PriceRecord(start + hour, flight, previousReadAt = start)), start + hour),
                DateHistory(nextDate, listOf(PriceRecord(start, nextFlight)), start),
            ),
            saved(),
        )
    }

    @Test
    fun `an unchanged fare only moves the time of the last read`() {
        record(date, flight, start)
        val content = file.readText()
        record(date, flight, start + hour)

        assertEquals(content, file.readText())
        assertEquals(listOf(PriceRecord(start, flight)), saved().single().records)
        assertEquals(start + hour, saved().single().lastReadAt)
    }

    @Test
    fun `unchanged absence of flights is recorded once`() {
        record(date, null, start)
        record(date, null, start + hour)

        assertEquals(1, saved().single().records.size)
    }

    @Test
    fun `a line cut short anywhere is skipped and does not damage the next one`() {
        record(date, null, start)
        val before = file.readText()
        record(date, flight, start + hour)
        val whole = file.readText()
        val dearer = flight.copy(price = flight.price + 1)

        (before.length + 1 until whole.length).forEach { length ->
            file.writeText(whole.take(length))
            assertEquals(listOf(start to null), readings())

            record(date, dearer, start + 2 * hour)
            assertEquals(listOf(start to null, start + 2 * hour to dearer), readings())
        }
    }

    @Test
    fun `lines that are not records are skipped`() {
        record(date, flight, start)
        file.appendText("\n\u0000\u0000\u0000\nabc\n1\t2027-99-99\t-\tfalse\t-\t-\t-\t-\t.")

        assertEquals(listOf(PriceRecord(start, flight)), saved().single().records)
    }

    @Test
    fun `losing the last read times falls back to the last change`() {
        record(date, flight, start)
        File(folder.root, PriceHistory.READS_FILE).delete()

        assertEquals(start, saved().single().lastReadAt)
    }

    @Test
    fun `flight dates more than 30 days in the past are dropped`() {
        val today = LocalDate.of(2026, 12, 28)
        val kept = today.minusDays(30)
        val dropped = today.minusDays(31)
        listOf(kept, dropped).forEach { record(it, flight.copy(date = it), start - 40 * 24 * hour) }

        record(date, flight, start)

        assertEquals(listOf(kept, date), saved().map { it.date })
        assertTrue(dropped.toString() !in file.readText())
    }

    @Test
    fun `a storage failure is an IOException`() {
        val notAFolder = folder.newFile()

        assertThrows(IOException::class.java) { PriceHistory(notAFolder).record(date, flight, start, longestGap) }
    }

    @Test
    fun `each kind of change is told apart`() {
        val otherFlight = flight.copy(departure = "20:00")
        val cheaper = otherFlight.copy(price = flight.price - 1)
        val flights = listOf(null, flight, otherFlight, cheaper, flight, null, flight)
        val records = flights.mapIndexed { index, it -> PriceRecord(start + index * hour, it) }

        assertEquals(
            listOf(
                ChangeKind.NONE_YET, ChangeKind.NEW, ChangeKind.OTHER_FLIGHT, ChangeKind.CHEAPER,
                ChangeKind.DEARER, ChangeKind.SOLD_OUT, ChangeKind.NEW,
            ),
            DateHistory(date, records, start).changes.map { it.kind },
        )
    }

    @Test
    fun `change is described in words`() {
        assertEquals(
            "28/12 15:04  Vé mới  3.627.181đ  06:15 VietJet Air",
            PriceChange(ChangeKind.NEW, PriceRecord(start, flight)).describe(),
        )
        assertEquals("28/12 15:04  Hết vé", PriceChange(ChangeKind.SOLD_OUT, PriceRecord(start, null)).describe())
    }

    @Test
    fun `lowest price is the first time it was seen`() {
        val lowest = PriceRecord(start + hour, flight)
        val records = listOf(
            PriceRecord(start, flight.copy(price = flight.price + 1)), lowest,
            PriceRecord(start + 2 * hour, null), PriceRecord(start + 3 * hour, flight),
        )

        assertEquals(lowest, DateHistory(date, records, start).lowest)
        assertNull(DateHistory(date, listOf(PriceRecord(start, null)), start).lowest)
    }

    @Test
    fun `value in force is the last change at or before a time`() {
        val records = listOf(PriceRecord(start, flight), PriceRecord(start + hour, null))
        val dateHistory = DateHistory(date, records, start + 2 * hour)

        assertEquals(records[0], dateHistory.at(start + hour - 1))
        assertEquals(records[1], dateHistory.at(start + hour))
    }

    @Test
    fun `opens on the nearest upcoming date with a fare, otherwise the first date`() {
        fun history(date: LocalDate, flight: Flight?) = DateHistory(date, listOf(PriceRecord(start, flight)), start)
        val past = history(date.minusDays(1), flight)
        val empty = history(date, null)
        val withFare = history(nextDate, flight)
        val later = history(nextDate.plusDays(1), flight)

        assertEquals(withFare, listOf(past, empty, withFare, later).opening(today = date))
        assertEquals(past, listOf(past, empty).opening(today = date))
        assertNull(emptyList<DateHistory>().opening(today = date))
    }

    @Test
    fun `an unusual gap is recorded even when the fare is unchanged`() {
        val beforeGap = start + hour
        val afterGap = beforeGap + longestGap + 1
        record(date, flight, start)
        record(date, flight, beforeGap)
        record(date, flight, afterGap)

        assertEquals(
            listOf(PriceRecord(start, flight), PriceRecord(afterGap, flight, previousReadAt = beforeGap, afterGap = true)),
            saved().single().records,
        )
        assertEquals(listOf(ChangeKind.NEW), saved().single().changes.map { it.kind })
    }

    @Test
    fun `the longest usual gap is not a gap`() {
        record(date, flight, start)
        record(date, flight, start + longestGap)

        assertEquals(1, saved().single().records.size)
    }

    @Test
    fun `a gap stays a gap when the interval becomes longer`() {
        record(date, flight, start)
        record(date, null, start + 2 * hour)
        history.record(date, flight, start + 10 * hour, longestGap = 24 * hour)

        assertEquals(listOf(false, true, false), saved().single().records.map { it.afterGap })
    }

    @Test
    fun `price line stops at the last read before a gap`() {
        val cheaper = flight.copy(price = flight.price - 1)
        val records = listOf(
            PriceRecord(start, flight),
            PriceRecord(start + 9 * hour, cheaper, previousReadAt = start + 2 * hour, afterGap = true),
            PriceRecord(start + 10 * hour, flight, previousReadAt = start + 9 * hour),
            PriceRecord(start + 11 * hour, null, previousReadAt = start + 10 * hour),
        )
        val dateHistory = DateHistory(date, records, start + 12 * hour)

        assertEquals(
            listOf(
                PriceSpan(start, start + 2 * hour, flight.price),
                PriceSpan(start + 9 * hour, start + 10 * hour, cheaper.price),
                PriceSpan(start + 10 * hour, start + 11 * hour, flight.price),
            ),
            dateHistory.spans,
        )
        assertTrue(dateHistory.isUnchecked(start + 5 * hour))
        listOf(start + 2 * hour, start + 9 * hour, start + 11 * hour).forEach { assertFalse(dateHistory.isUnchecked(it)) }
    }

    @Test
    fun `price line reaches the last read`() {
        val lastRead = start + 3 * hour

        assertEquals(
            listOf(PriceSpan(start, lastRead, flight.price)),
            DateHistory(date, listOf(PriceRecord(start, flight)), lastRead).spans,
        )
    }

    @Test
    fun `a change found after a gap names the previous check`() {
        val record = PriceRecord(start + 9 * hour, flight, previousReadAt = start, afterGap = true)

        assertEquals(
            "29/12 00:04  Giảm giá  3.627.181đ  06:15 VietJet Air  (lần kiểm tra trước: 28/12 15:04)",
            PriceChange(ChangeKind.CHEAPER, record).describe(),
        )
    }

    private val otherTrip = Trip("Đà Nẵng - Buôn Ma Thuột / Đắk Lắk", 3)

    private fun historyOf(trip: Trip) = PriceHistory.of(folder.root, trip)

    @Test
    fun `history is kept apart by route and by passengers`() {
        val trips = listOf(Trip.DEFAULT, Trip.DEFAULT.copy(passengers = 1), otherTrip, otherTrip.copy(route = "Đa Nang - Vinh"))
        trips.forEachIndexed { index, trip ->
            historyOf(trip).record(date, flight.copy(price = flight.price + index), start, longestGap)
        }

        trips.forEachIndexed { index, trip ->
            assertEquals(flight.price + index, historyOf(trip).dates().single().current!!.price)
        }
    }

    @Test
    fun `history from before trips moves to the default trip once`() {
        record(date, flight, start)
        record(date, flight, start + hour)
        val before = saved()

        repeat(2) {
            assertEquals(emptyList<DateHistory>(), historyOf(otherTrip).dates())
            assertEquals(before, historyOf(Trip.DEFAULT).dates())
        }
        assertFalse(file.exists())
    }

    @Test
    fun `an interrupted move is completed the next time`() {
        record(date, flight, start)
        record(date, flight, start + hour)
        val before = saved()
        val reads = File(folder.root, PriceHistory.READS_FILE)
        val savedReads = reads.readText()
        reads.delete()
        historyOf(Trip.DEFAULT)
        reads.writeText(savedReads)

        assertEquals(before, historyOf(Trip.DEFAULT).dates())
    }

    @Test
    fun `new history is never overwritten by an old file`() {
        historyOf(Trip.DEFAULT).record(date, flight, start, longestGap)
        val recorded = historyOf(Trip.DEFAULT).dates()
        record(nextDate, null, start)

        assertEquals(recorded, historyOf(Trip.DEFAULT).dates())
        assertTrue(file.exists())
    }
}
