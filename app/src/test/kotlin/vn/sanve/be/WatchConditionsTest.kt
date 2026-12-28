package vn.sanve.be

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WatchConditionsTest {
    private val first = LocalDate.of(2027, 1, 29)
    private val last = LocalDate.of(2027, 2, 1)
    private val valid = WatchConditions(4_500_000, 30, first, last)

    @Test
    fun `range includes both ends and crosses the month`() =
        assertEquals(listOf(first, first.plusDays(1), first.plusDays(2), last), valid.dates)

    @Test
    fun `one day is a valid range`() {
        val oneDay = valid.copy(lastDate = first)

        assertEquals(listOf(first), oneDay.dates)
        assertNull(oneDay.error(first))
    }

    @Test
    fun `end before start is rejected`() =
        assertNotNull(valid.copy(lastDate = first.minusDays(1)).error(first.minusDays(1)))

    @Test
    fun `range is valid until its end date has passed`() {
        assertNull(valid.error(last))
        assertNotNull(valid.error(last.plusDays(1)))
    }

    @Test
    fun `range is limited to the maximum number of days`() {
        val longest = valid.copy(lastDate = first.plusDays(WatchConditions.MAX_DAYS - 1))

        assertEquals(WatchConditions.MAX_DAYS.toInt(), longest.dates.size)
        assertNull(longest.error(first))
        assertNotNull(longest.copy(lastDate = longest.lastDate.plusDays(1)).error(first))
    }

    @Test
    fun `threshold must be above zero`() {
        assertNull(valid.copy(threshold = 1).error(first))
        assertNotNull(valid.copy(threshold = 0).error(first))
    }

    @Test
    fun `interval must stay within its limits`() {
        assertNull(valid.copy(intervalMinutes = WatchConditions.MIN_INTERVAL).error(first))
        assertNotNull(valid.copy(intervalMinutes = WatchConditions.MIN_INTERVAL - 1).error(first))
        assertNotNull(valid.copy(intervalMinutes = WatchConditions.MAX_INTERVAL + 1).error(first))
    }

    @Test
    fun `number is read with or without separators and shown with dots`() {
        val value = 4_500_000L

        listOf("4500000", "4.500.000", "4,500,000", " 4 500 000 ").forEach { assertEquals(value, parseNumber(it)) }
        assertEquals("4.500.000", formatNumber(value))
        assertEquals("999", formatNumber(999))
    }

    @Test
    fun `text that is not a number is not a valid threshold`() =
        listOf("", "...", "99999999999999999999").forEach {
            assertNotNull(valid.copy(threshold = parseNumber(it)).error(first))
        }

    @Test
    fun `next check is counted from the last one`() {
        val minute = 60_000L
        val sinceLastCheck = 20 * minute

        assertEquals(10 * minute, valid.copy(intervalMinutes = 30).delayMs(sinceLastCheck))
        assertEquals(0, valid.copy(intervalMinutes = 15).delayMs(sinceLastCheck))
    }

    @Test
    fun `usual gap allows two intervals and ten minutes`() =
        assertEquals(70 * 60_000L, valid.copy(intervalMinutes = 30).longestGapMs)
}
