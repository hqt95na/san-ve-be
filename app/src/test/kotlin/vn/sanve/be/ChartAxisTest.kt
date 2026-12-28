package vn.sanve.be

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartAxisTest {
    private val hour = 3_600_000L
    private val start = LocalDateTime.of(2026, 12, 28, 15, 4).atZone(VIETNAM).toInstant().toEpochMilli()

    private fun assertReadable(axis: Axis, values: List<Long>) {
        assertTrue(values.all { it > axis.min && it < axis.max })
        assertTrue("${axis.ticks}", axis.ticks.size in 3..5)
        assertTrue(axis.ticks.all { it in axis.min..axis.max })
        assertEquals(axis.ticks.size, axis.ticks.map { it.label }.toSet().size)
    }

    private operator fun ClosedRange<Long>.contains(tick: Tick) = tick.value in this

    @Test
    fun `price axis is readable for one, equal, close and distant prices`() {
        val threshold = 4_500_000L
        listOf(
            listOf(3_627_181L),
            listOf(threshold),
            listOf(threshold, threshold),
            listOf(3_627_181L, 3_627_181L),
            listOf(4_499_000L, 4_501_000L),
            listOf(890_000L, 12_345_678L),
        ).forEach { assertReadable(priceAxis(it, threshold), it + threshold) }
    }

    @Test
    fun `price axis is readable whatever the distance to the threshold`() {
        val threshold = 4_500_000L
        (0L..8_000_000L step 37_000).forEach { assertReadable(priceAxis(listOf(threshold + it), threshold), listOf(threshold)) }
    }

    @Test
    fun `price labels are short`() {
        assertEquals(listOf("3,5tr", "4tr", "4,5tr"), priceAxis(listOf(3_300_000), 4_700_000).ticks.map { it.label })
    }

    @Test
    fun `time axis of a single read surrounds it`() {
        val axis = timeAxis(start, start)

        assertTrue(axis.min < start && axis.max > start)
        assertTrue(axis.ticks.isNotEmpty())
    }

    @Test
    fun `time axis shows hours within a day and dates over several days`() {
        assertEquals(listOf("15:00", "16:00", "17:00", "18:00"), timeAxis(start, start + 3 * hour).ticks.map { it.label })
        assertEquals(listOf("29/12", "30/12", "31/12"), timeAxis(start, start + 72 * hour).ticks.map { it.label })
    }

    @Test
    fun `time axis never crowds its labels`() {
        generateSequence(hour) { it * 3 / 2 }.takeWhile { it < 120 * 24 * hour }.forEach { span ->
            assertTrue(timeAxis(start, start + span).ticks.size in 1..4)
        }
    }
}
