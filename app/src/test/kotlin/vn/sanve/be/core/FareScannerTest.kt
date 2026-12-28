package vn.sanve.be.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FareScannerTest {
    private val jan28 = LocalDate.of(2027, 1, 28)
    private val jan29 = LocalDate.of(2027, 1, 29)
    private val jan30 = LocalDate.of(2027, 1, 30)
    private val jan31 = LocalDate.of(2027, 1, 31)
    private val feb1 = LocalDate.of(2027, 2, 1)
    private val watchedDates = listOf(jan29, jan30, jan31, feb1)

    private fun flight(date: LocalDate, departure: String, price: Long) =
        Flight(date, departure, "23:15", "VietJet Air", price)

    private fun fakeBe(vararg flights: Flight, selected: LocalDate = jan29) =
        FakeBe(flights.groupBy { it.date }, selected)

    private class Outcome(val read: Map<LocalDate, Flight?>, val errors: List<String>) {
        val flights = read.values.filterNotNull()
    }

    private fun FakeBe.scanResult(vararg dates: LocalDate): Outcome {
        val read = linkedMapOf<LocalDate, Flight?>()
        val errors = FareScanner(this, Trip.DEFAULT).scan(dates.toList()) { date, cheapest -> read[date] = cheapest }
        return Outcome(read, errors)
    }

    private fun FakeBe.scan(vararg dates: LocalDate): List<Flight> {
        val result = scanResult(*dates)
        assertEquals(emptyList<String>(), result.errors)
        assertEquals(dates.toSet(), result.read.keys)
        return result.flights
    }

    /** Scans a failing date followed by a good one and returns the failing date's error. */
    private fun FakeBe.errorBefore(good: Flight, failing: LocalDate): String {
        val result = scanResult(failing, good.date)
        assertEquals(mapOf(good.date to good), result.read)
        return result.errors.single()
    }

    private fun FakeBe.scanFails(vararg dates: LocalDate): String =
        assertThrows(ScanException::class.java) { scan(*dates) }.message!!

    @Test
    fun `scans every date from the home screen`() {
        val flights = watchedDates.mapIndexed { index, date -> flight(date, "05:35", 4_737_181L + index * 100_000) }
        val be = fakeBe(*flights.toTypedArray())

        assertEquals(flights, be.scan(*watchedDates.toTypedArray()))
        assertEquals(listOf(Clickable.TravelTile, Clickable.SearchButton), be.clicks.take(2))
    }

    @Test
    fun `reports null for every date without flights`() {
        val result = fakeBe().scanResult(*watchedDates.toTypedArray())

        assertEquals(watchedDates.associateWith { null }, result.read)
        assertEquals(emptyList<String>(), result.errors)
    }

    @Test
    fun `equal lowest fares are told apart by departure, then airline, whatever the card order`() {
        val price = 4_000_000L
        val chosen = flight(jan29, "05:35", price).copy(airline = "Bamboo Airways")
        val cards = listOf(flight(jan29, "09:00", price), flight(jan29, "05:35", price), chosen)

        listOf(cards, cards.reversed()).forEach { assertEquals(listOf(chosen), fakeBe(*it.toTypedArray()).scan(jan29)) }
    }

    @Test
    fun `reports only the cheapest fare of a date`() {
        val cheapest = flight(jan29, "09:00", 4_000_000)
        val be = fakeBe(cheapest, flight(jan29, "05:35", 4_000_500), flight(jan29, "10:00", 5_000_000))

        assertEquals(listOf(cheapest), be.scan(jan29))
    }

    @Test
    fun `reports each date before moving to the next`() {
        val be = fakeBe(flight(jan29, "05:35", 4_000_000), flight(jan30, "09:00", 5_000_000))
        val clicksWhenRead = mutableListOf<Clickable>()

        FareScanner(be, Trip.DEFAULT).scan(listOf(jan29, jan30)) { _, _ -> clicksWhenRead += be.clicks.last() }

        assertEquals(listOf(Clickable.SearchButton, Clickable.Date(30, 1)), clicksWhenRead)
    }

    @Test
    fun `an exception from the callback propagates unchanged`() {
        val failure = IllegalStateException("callback")

        val thrown = assertThrows(IllegalStateException::class.java) {
            FareScanner(fakeBe(), Trip.DEFAULT).scan(listOf(jan29)) { _, _ -> throw failure }
        }

        assertSame(failure, thrown)
    }

    @Test
    fun `a date that briefly looks empty is not reported as having no flights`() {
        val flight = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(flight).apply { looksEmptyFor = 2_000 }

        assertEquals(listOf(flight), be.scan(jan29))
    }

    @Test
    fun `waits for stale cards to be replaced`() {
        val old = flight(jan29, "05:35", 4_000_000)
        val new = flight(jan30, "09:00", 5_000_000)
        val be = fakeBe(old, new).apply {
            knownTabs += jan30
            cardDelay = 10_000
        }

        assertEquals(listOf(old, new), be.scan(jan29, jan30))
    }

    @Test
    fun `waits for stale cards even when both dates have the same lowest fare`() {
        val old = flight(jan29, "05:35", 4_000_000)
        val new = flight(jan30, "09:00", old.price)
        val be = fakeBe(old, new).apply {
            knownTabs += jan30
            cardDelay = 2_000
        }

        assertEquals(listOf(old, new), be.scan(jan29, jan30))
    }

    @Test
    fun `ignores stale cards of the date shown before the first watched date`() {
        val old = flight(jan28, "05:35", 4_000_000)
        val new = flight(jan29, "09:00", old.price)
        val be = fakeBe(old, new, selected = jan28).apply {
            knownTabs += jan29
            cardDelay = 2_000
        }

        assertEquals(listOf(new), be.scan(jan29))
    }

    @Test
    fun `waits for stale cards when the tab price arrives late but before the cards`() {
        val old = flight(jan29, "05:35", 4_000_000)
        val new = flight(jan30, "09:00", old.price)
        val be = fakeBe(old, new).apply {
            tabPriceDelay = 5_000
            cardDelay = 6_000
        }

        assertEquals(listOf(old, new), be.scan(jan29, jan30))
    }

    @Test
    fun `stale cards on a date without flights are not read`() {
        val old = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(old).apply {
            knownTabs += jan30
            cardDelay = 10_000
        }

        assertEquals(listOf(old), be.scan(jan29, jan30))
    }

    @Test
    fun `cards that never leave a date without flights are an error rather than no flights`() {
        val old = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(old).apply {
            knownTabs += setOf(jan29, jan30)
            cardDelay = Long.MAX_VALUE / 2
        }

        val result = be.scanResult(jan29, jan30)

        assertEquals(listOf(old), result.flights)
        assertTrue("30/01/2027" in result.errors.single())
    }

    @Test
    fun `scans a fourteen day range across the year boundary`() {
        val dates = (0L..13L).map(LocalDate.of(2026, 12, 26)::plusDays)
        val flights = dates.mapIndexed { index, date -> flight(date, "05:35", 4_000_000L + index * 100_000) }
        val be = fakeBe(*flights.toTypedArray(), selected = dates.first())

        assertEquals(flights, be.scan(*dates.toTypedArray()))
    }

    @Test
    fun `hops over the year boundary in both directions`() {
        val december = flight(LocalDate.of(2026, 12, 29), "05:35", 4_000_000)
        val january = flight(LocalDate.of(2027, 1, 2), "09:00", 5_000_000)
        val be = fakeBe(december, january, selected = december.date)

        assertEquals(listOf(january, december), be.scan(january.date, december.date))
        assertEquals(
            listOf(Clickable.Date(31, 12), Clickable.Date(2, 1), Clickable.Date(31, 12), Clickable.Date(29, 12)),
            be.clicks.filterIsInstance<Clickable.Date>(),
        )
    }

    @Test
    fun `reaches a date several weeks away`() {
        val far = flight(jan29, "05:35", 4_000_000)

        assertEquals(listOf(far), fakeBe(far, selected = jan29.minusWeeks(8)).scan(jan29))
    }

    @Test
    fun `stops hopping when the tabs do not move`() {
        val be = fakeBe(selected = jan28).apply { tabsStuckAround = jan28 }

        assertTrue("01/02/2027" in be.scanResult(feb1).errors.single())
        assertEquals(1, be.clicks.filterIsInstance<Clickable.Date>().size)
    }

    @Test
    fun `stops hopping when a tab click has no effect`() {
        val be = fakeBe(selected = jan28).apply { ignoresTabClicks = true }

        assertTrue("01/02/2027" in be.scanResult(feb1).errors.single())
        assertEquals(1, be.clicks.filterIsInstance<Clickable.Date>().size)
    }

    @Test
    fun `a date beyond the hop limit is reported`() {
        val be = fakeBe(selected = jan29.minusDays(80))

        assertTrue("29/01/2027" in be.scanResult(jan29).errors.single())
        assertEquals(30, be.clicks.filterIsInstance<Clickable.Date>().size)
    }

    @Test
    fun `an unreachable tab does not discard the other dates`() {
        val good = flight(jan31, "05:35", 4_000_000)
        val be = fakeBe(good).apply { unreachableTabs += jan30 }

        assertTrue("30/01/2027" in be.errorBefore(good, failing = jan30))
    }

    @Test
    fun `a tab price that does not match the cards does not discard the other dates`() {
        val good = flight(jan30, "09:00", 5_000_000)
        val be = fakeBe(flight(jan29, "05:35", 4_000_000), good).apply { wrongTabPrices += jan29 }

        assertTrue("29/01/2027" in be.errorBefore(good, failing = jan29))
    }

    @Test
    fun `an unreadable card does not discard the next date even while it lingers`() {
        val good = flight(jan30, "09:00", 5_000_000)
        val be = fakeBe(flight(jan29, "??", 4_000_000), good).apply { knownTabs += jan30 }

        val error = be.errorBefore(good, failing = jan29)

        assertTrue("29/01/2027" in error)
        assertTrue("Không đọc được thẻ" in error)
    }

    @Test
    fun `fares that never load are reported per date`() {
        val be = fakeBe(flight(jan29, "05:35", 4_000_000)).apply { cardDelay = Long.MAX_VALUE / 2 }

        val result = be.scanResult(jan29, jan30)

        assertEquals(emptyList<Flight>(), result.flights)
        assertEquals(2, result.errors.size)
        assertTrue("29/01/2027" in result.errors[0])
        assertTrue("30/01/2027" in result.errors[1])
    }

    @Test
    fun `Be leaving the foreground fails the scan after reporting the dates already read`() {
        val flight = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(flight)
        val read = mutableListOf<Flight?>()

        val failure = assertThrows(ScanException::class.java) {
            FareScanner(be, Trip.DEFAULT).scan(listOf(jan29, jan30)) { _, cheapest ->
                read += cheapest
                be.foregroundFrom = Long.MAX_VALUE
            }
        }

        assertEquals(listOf(flight), read)
        assertTrue("hộp thoại khác che" in failure.message!!)
    }

    @Test
    fun `Be leaving while the last tab is being clicked fails the scan`() {
        val be = fakeBe().apply { unreachableTabs += jan30 }
        be.onSleep = { if (be.clicks.lastOrNull() is Clickable.Date) be.foregroundFrom = Long.MAX_VALUE }

        assertTrue("Không mở được Be" in be.scanFails(jan30))
    }

    @Test
    fun `Be closing after a back mentions a possible logout`() {
        val be = fakeBe().apply {
            page = FakeBe.Page.LOGIN
            leavesOnBack = true
        }

        assertTrue("đăng xuất" in be.scanFails(jan29))
    }

    @Test
    fun `accepts identical fares on consecutive dates`() {
        val first = flight(jan29, "05:35", 4_000_000)
        val second = first.copy(date = jan30)

        assertEquals(listOf(first, second), fakeBe(first, second).scan(jan29, jan30))
    }

    @Test
    fun `reaches a far away date through visible tabs`() {
        val far = flight(feb1, "05:35", 4_000_000)
        val be = fakeBe(far, selected = LocalDate.of(2027, 1, 25))

        assertEquals(listOf(far), be.scan(feb1))
        assertEquals(
            listOf(Clickable.Date(27, 1), Clickable.Date(29, 1), Clickable.Date(31, 1), Clickable.Date(1, 2)),
            be.clicks.filterIsInstance<Clickable.Date>(),
        )
    }

    @Test
    fun `resumes from results with a fresh search`() {
        val flight = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(flight).apply { page = FakeBe.Page.RESULTS }

        assertEquals(listOf(flight), be.scan(jan29))
        assertEquals(1, be.backs)
        assertEquals(listOf<Clickable>(Clickable.SearchButton), be.clicks)
    }

    @Test
    fun `selects the plane tab when the form shows another transport`() {
        val be = fakeBe().apply {
            page = FakeBe.Page.FORM
            planeTabSelected = false
        }

        be.scan(jan29)

        assertEquals(listOf(Clickable.PlaneTab, Clickable.SearchButton), be.clicks)
    }

    @Test
    fun `fails after five backs when no known screen is reached`() {
        val be = fakeBe().apply { page = FakeBe.Page.LOGIN }

        assertTrue("đăng xuất" in be.scanFails(jan29))
        assertEquals(5, be.backs)
        assertTrue(be.clicks.isEmpty())
    }

    @Test
    fun `rejects a wrong passenger count`() {
        val wrongPassengers = 1
        val be = fakeBe().apply { passengers = wrongPassengers }

        assertTrue("$wrongPassengers hành khách" in be.scanFails(jan29))
    }

    @Test
    fun `rejects a wrong route`() {
        val wrongTrip = Trip.DEFAULT.copy(route = "Hồ Chí Minh - Hà Nội")

        assertTrue(wrongTrip.describe() in fakeBe().showing(wrongTrip).scanFails(jan29))
    }

    @Test
    fun `waits for the coach mark to go away`() {
        val flight = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(flight).apply { coachMarkUntil = 8_000 }

        assertEquals(listOf(flight), be.scan(jan29))
    }

    @Test
    fun `waits for Be to come to the foreground`() {
        val flight = flight(jan29, "05:35", 4_000_000)
        val be = fakeBe(flight).apply { foregroundFrom = 20_000 }

        assertEquals(listOf(flight), be.scan(jan29))
    }

    @Test
    fun `fails when Be never comes to the foreground`() {
        val be = fakeBe().apply { foregroundFrom = Long.MAX_VALUE }

        assertTrue("hộp thoại khác che" in be.scanFails(jan29))
        assertFalse(be.now() > 26_000)
    }

    @Test
    fun `interruption is not swallowed`() {
        val be = fakeBe(flight(jan29, "05:35", 4_000_000))
        be.onSleep = { if (Clickable.SearchButton in be.clicks) throw InterruptedException() }

        assertThrows(InterruptedException::class.java) { be.scan(jan29) }
    }

    @Test
    fun `reads the captured results screen`() {
        val results = FixtureLoader.load("results_2801_top.xml")
        val be = object : BeDevice {
            var searched = false
            var clock = 0L
            override fun openBe() = Unit
            override fun snapshot() = if (searched) results else FixtureLoader.load("form.xml")
            override fun click(target: Clickable): Boolean {
                searched = searched || target == Clickable.SearchButton
                return true
            }
            override fun back() = Unit
            override fun sleep(ms: Long) {
                clock += ms
            }
            override fun now() = clock
        }
        var read: Flight? = null

        FareScanner(be, Trip.DEFAULT).scan(listOf(jan28)) { _, cheapest -> read = cheapest }

        assertEquals(BeScreen(results).flights(jan28).first(), read)
    }

    private val otherTrip = Trip("Đà Nẵng - Buôn Ma Thuột", 3)

    private fun FakeBe.showing(trip: Trip) = apply {
        route = trip.route
        passengers = trip.passengers
    }

    @Test
    fun `reads the trip from home, form and results without touching a date`() {
        listOf(FakeBe.Page.HOME, FakeBe.Page.FORM, FakeBe.Page.RESULTS).forEach { start ->
            val be = fakeBe().showing(otherTrip).apply { page = start }

            assertEquals(otherTrip, FareScanner(be, Trip.DEFAULT).readTrip())
            assertEquals(Clickable.SearchButton, be.clicks.last())
            assertTrue(be.clicks.none { it is Clickable.Date })
        }
    }

    @Test
    fun `reading the trip fails when the header has no route`() {
        listOf("", "btn_close_screen").forEach { label ->
            val be = fakeBe().apply { route = label }

            assertThrows(ScanException::class.java) { FareScanner(be, Trip.DEFAULT).readTrip() }
        }
    }

    @Test
    fun `scans another trip`() {
        val fare = flight(jan29, "05:35", 1_200_000)
        val read = mutableListOf<Flight?>()

        FareScanner(fakeBe(fare).showing(otherTrip), otherTrip).scan(listOf(jan29)) { _, cheapest -> read += cheapest }

        assertEquals(listOf<Flight?>(fare), read)
    }

    @Test
    fun `mismatch names both trips and the way out`() {
        val message = fakeBe().showing(otherTrip).scanFails(jan29)

        assertTrue(otherTrip.describe() in message)
        assertTrue(Trip.DEFAULT.describe() in message)
        assertTrue("Lấy chặng từ Be" in message)
    }
}
