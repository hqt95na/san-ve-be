package vn.sanve.be.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BeScreenTest {
    private val date = LocalDate.of(2027, 1, 28)
    private val top = fixture("results_2801_top.xml")
    private val end = fixture("results_2801_end.xml")
    private val empty = fixture("empty_2901.xml")

    private fun fixture(name: String) = BeScreen(FixtureLoader.load(name))
    private fun screen(vararg labels: String) = BeScreen(labels.map(::node))

    @Test
    fun `recognises each captured screen`() {
        assertEquals(ScreenKind.HOME, fixture("home.xml").kind)
        assertEquals(ScreenKind.FORM, fixture("form.xml").kind)
        assertEquals(ScreenKind.RESULTS, top.kind)
        assertEquals(ScreenKind.RESULTS, end.kind)
        assertEquals(ScreenKind.RESULTS, empty.kind)
        assertEquals(ScreenKind.OTHER, screen("Đăng nhập").kind)
    }

    @Test
    fun `form on another transport tab is still the form but has no search button`() {
        val busForm = screen("Vé đi lại", "Xe\u00a0khách", "Máy\u00a0bay", "Tìm vé xe khách")

        assertEquals(ScreenKind.FORM, busForm.kind)
        assertFalse(busForm.hasSearchButton)
        assertTrue(fixture("form.xml").hasSearchButton)
    }

    @Test
    fun `reads results header`() {
        assertEquals(ResultsHeader("Hồ Chí Minh - Vinh", date, 2), top.header)
        assertNull(fixture("form.xml").header)
    }

    @Test
    fun `reads date tabs with their status`() {
        val expected = listOf(
            DateTab(26, 1, "Xem"),
            DateTab(27, 1, "Xem"),
            DateTab(28, 1, "4.737k"),
            DateTab(29, 1, "--"),
            DateTab(30, 1, "Xem"),
        )

        assertEquals(expected, top.tabs)
    }

    @Test
    fun `reads flights from the top of the list`() {
        val flights = top.flights(date)

        assertEquals(3, flights.size)
        assertEquals(Flight(date, "05:35", "07:15", "Sun PhuQuoc Airways", 4_737_181), flights.first())
    }

    @Test
    fun `reads flights from the end of the list including clipped cards`() {
        val flights = end.flights(date)

        assertEquals(4, flights.size)
        assertEquals(Flight(date, "00:55", "02:55", "Vietnam Airlines", 6_506_181), flights.last())
    }

    @Test
    fun `reads cards that start with a suggestion badge`() {
        val suggestedDate = LocalDate.of(2027, 1, 27)
        val suggested = fixture("results_2701_suggested.xml")
        val lowestPrice = 3_627_181L
        val expected = listOf(
            Flight(suggestedDate, "06:15", "08:05", "VietJet Air", lowestPrice),
            Flight(suggestedDate, "07:10", "09:00", "VietJet Air", lowestPrice),
            Flight(suggestedDate, "15:55", "17:45", "VietJet Air", lowestPrice),
        )

        assertEquals(ResultsHeader("Hồ Chí Minh - Vinh", suggestedDate, 2), suggested.header)
        assertEquals(expected, suggested.flights(suggestedDate))
    }

    @Test
    fun `date without flights is empty`() {
        assertTrue(empty.isEmpty)
        assertEquals(emptyList<Flight>(), empty.flights(date))
        assertFalse(top.isEmpty)
    }

    @Test
    fun `detects coach mark`() {
        assertTrue(screen("Bạn có thể theo dõi giá\u00a0chặng bay tại đây").hasCoachMark)
        assertFalse(top.hasCoachMark)
    }

    @Test
    fun `price card that cannot be parsed throws`() {
        val malformed = listOf(
            "05:35\nSGN\n4.737.181₫/vé\nVietJet Air",
            "05:35\nSGN\n07:15\nVII\nLiên hệ₫/vé\nVietJet Air",
            "05:35\nSGN\n07:15\nVII\n4.737.181₫/vé",
        )

        malformed.forEach { label ->
            assertThrows(label, IllegalStateException::class.java) { screen(label).flights(date) }
        }
    }
}
