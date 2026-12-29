package vn.sanve.be

import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.sanve.be.core.Flight
import vn.sanve.be.core.ScanException
import vn.sanve.be.core.Trip

class WatchCycleTest {
    private val today = LocalDate.of(2027, 1, 30)
    private val yesterday = today.minusDays(1)
    private val tomorrow = today.plusDays(1)
    private val threshold = 4_500_000L
    private val cheap = Flight(today, "05:35", "07:15", "Vietnam Airlines", threshold - 1)
    private val cheapTomorrow = Flight(tomorrow, "06:15", "08:05", "VietJet Air", threshold - 2)
    private val dateError = "Ngày 31/01/2027: Giá tải quá lâu"
    private val offline = TelegramException("mất mạng", temporary = true)

    private class FakeState : WatchState {
        val prices = mutableMapOf<LocalDate, Long>()
        override var errorLevel = ErrorLevel.NONE
        override fun notifiedPrice(date: LocalDate) = prices[date]
        override fun setNotifiedPrice(date: LocalDate, price: Long?) {
            if (price == null) prices.remove(date) else prices[date] = price
        }
    }

    private val state = FakeState()
    private var trip = Trip.DEFAULT
    private val sent = mutableListOf<String>()
    private var telegramError: Exception? = null
    private var telegramErrorFor: String? = null
    private var scannedDates = emptyList<LocalDate>()

    private var fares: Map<LocalDate, Flight?> = mapOf(today to cheap, tomorrow to null)
    private var dateErrors = emptyList<String>()
    private var failure: Exception? = null
    private var storageError: Exception? = null
    private var notifyErrors = true
    private val recorded = mutableListOf<Pair<LocalDate, Flight?>>()

    private fun run(dates: List<LocalDate> = listOf(today, tomorrow)): CycleResult {
        val cycle = WatchCycle(
            scan = { remaining, onDate ->
                scannedDates = remaining
                fares.forEach { (date, cheapest) -> onDate(date, cheapest) }
                failure?.let { throw it }
                dateErrors
            },
            send = { text ->
                telegramError?.let { throw it }
                if (telegramErrorFor?.let { it in text } == true) throw offline
                sent += text
            },
            trip = trip,
            state = state,
            record = { date, cheapest -> storageError?.let { throw it }; recorded += date to cheapest },
            notifyErrors = notifyErrors,
        )
        return cycle.run(dates, threshold, today)
    }

    @Test
    fun `sends a fare under the threshold and records it`() {
        run()

        val message = sent.single()
        assertTrue(cheap.departure in message && cheap.arrival in message && cheap.airline in message)
        assertTrue("30/01/2027" in message && "4.499.999đ" in message)
        assertEquals(mapOf(today to cheap.price), state.prices)
    }

    @Test
    fun `alert names the trip`() {
        trip = Trip("Đà Nẵng - Hà Nội", 3)

        run()

        assertTrue("Đà Nẵng → Hà Nội, 3 hành khách" in sent.single())
    }

    @Test
    fun `fare at the threshold is not sent`() {
        fares = mapOf(today to cheap.copy(price = threshold))

        run()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun `each date is sent before the next one is read`() {
        fares = mapOf(today to cheap, tomorrow to cheapTomorrow)
        failure = ScanException("Không mở được Be")

        run()

        assertTrue(cheap.airline in sent[0])
        assertTrue(cheapTomorrow.airline in sent[1])
        assertTrue(failure!!.message!! in sent[2])
        assertEquals(mapOf(today to cheap.price, tomorrow to cheapTomorrow.price), state.prices)
    }

    @Test
    fun `same price is sent once, a further drop is sent again`() {
        run()
        run()
        assertEquals(1, sent.size)

        val dropped = cheap.copy(price = cheap.price - 100_000)
        fares = mapOf(today to dropped)
        run()

        assertEquals(2, sent.size)
        assertEquals(dropped.price, state.prices[today])
    }

    @Test
    fun `fare that disappears and comes back is sent again`() {
        listOf(null, cheap.copy(price = threshold)).forEach { gone ->
            fares = mapOf(today to cheap)
            run()
            fares = mapOf(today to gone)
            run()
            assertNull(state.prices[today])
        }

        assertEquals(2, sent.size)
    }

    @Test
    fun `date that could not be read keeps its notified price`() {
        run()
        fares = emptyMap()
        dateErrors = listOf(dateError)
        run()

        assertEquals(cheap.price, state.prices[today])
    }

    @Test
    fun `fare whose message failed is retried next cycle`() {
        telegramError = offline
        val log = run().log
        assertTrue(offline.message!! in log)
        assertTrue(state.prices.isEmpty())

        telegramError = null
        run()

        assertTrue(cheap.airline in sent.single())
        assertEquals(mapOf(today to cheap.price), state.prices)
    }

    @Test
    fun `scans only dates that have not passed, in order`() {
        fares = emptyMap()

        val result = run(listOf(tomorrow, yesterday, today))

        assertEquals(listOf(today, tomorrow), scannedDates)
        assertFalse(result.finished)
    }

    @Test
    fun `one error message, then one recovery message`() {
        fares = emptyMap()
        failure = ScanException("Điện thoại đang khóa")
        val log = run().log
        run()
        assertTrue(failure!!.message!! in log)
        assertTrue(failure!!.message!! in sent.single())

        failure = null
        run()
        run()

        assertEquals(2, sent.size)
        assertEquals(ErrorLevel.NONE, state.errorLevel)
    }

    @Test
    fun `a long-lasting failure on one date never stops alerts for the others`() {
        fares = emptyMap()
        dateErrors = listOf(dateError)
        run()
        assertTrue(dateError in sent.single())
        assertEquals(ErrorLevel.PARTIAL, state.errorLevel)

        fares = mapOf(today to cheap)
        run()

        assertEquals(2, sent.size)
        assertTrue(cheap.airline in sent.last())
    }

    @Test
    fun `a full failure is reported even after a partial one`() {
        fares = emptyMap()
        dateErrors = listOf(dateError)
        run()
        failure = ScanException("Không mở được Be")
        run()
        run()

        assertEquals(2, sent.size)
        assertTrue(failure!!.message!! in sent.last())
        assertEquals(ErrorLevel.FULL, state.errorLevel)
    }

    @Test
    fun `no readable date at all is reported even after a partial failure`() {
        state.errorLevel = ErrorLevel.PARTIAL
        val otherError = "Ngày 30/01/2027: Giá tải quá lâu"
        fares = emptyMap()
        dateErrors = listOf(otherError, dateError)

        run()

        assertTrue(otherError in sent.single() && dateError in sent.single())
        assertEquals(ErrorLevel.FULL, state.errorLevel)
    }

    @Test
    fun `a failed send does not stop the other dates`() {
        fares = mapOf(today to cheap, tomorrow to cheapTomorrow)
        telegramErrorFor = cheap.airline

        val log = run().log

        assertEquals(mapOf(tomorrow to cheapTomorrow.price), state.prices)
        assertTrue(cheapTomorrow.airline in sent[0])
        assertTrue(offline.message!! in sent[1])
        assertTrue(offline.message!! in log)
        assertEquals(ErrorLevel.FULL, state.errorLevel)
    }

    @Test
    fun `log names the cheapest fare and its date`() {
        fares = mapOf(today to cheap, tomorrow to cheapTomorrow)
        assertEquals("Xem 2 ngày, rẻ nhất 4.499.998đ (31/01), báo 2 vé", run().log)

        fares = mapOf(today to null, tomorrow to null)
        assertEquals("Xem 2 ngày, chưa có chuyến nào", run().log)
    }

    @Test
    fun `improving from full to partial is silent, but getting worse again is not`() {
        state.errorLevel = ErrorLevel.FULL
        fares = emptyMap()
        dateErrors = listOf(dateError)
        run()
        assertTrue(sent.isEmpty())
        assertEquals(ErrorLevel.PARTIAL, state.errorLevel)

        failure = ScanException("Không mở được Be")
        run()

        assertTrue(failure!!.message!! in sent.single())
    }

    @Test
    fun `unsent error message is retried`() {
        ErrorLevel.entries.minus(ErrorLevel.FULL).forEach { known ->
            state.errorLevel = known
            sent.clear()
            fares = emptyMap()
            failure = ScanException("Không mở được Be")
            telegramError = offline
            run()
            assertEquals(known, state.errorLevel)

            telegramError = null
            run()

            assertTrue(failure!!.message!! in sent.single())
            assertEquals(ErrorLevel.FULL, state.errorLevel)
        }
    }

    @Test
    fun `unsent recovery message is retried`() {
        state.errorLevel = ErrorLevel.PARTIAL
        fares = emptyMap()
        telegramError = offline
        run()
        assertEquals(ErrorLevel.PARTIAL, state.errorLevel)

        telegramError = null
        run()

        assertEquals(1, sent.size)
        assertEquals(ErrorLevel.NONE, state.errorLevel)
    }

    @Test
    fun `unexpected exception is reported without its text`() {
        val secret = "chi tiết nội bộ"
        fares = emptyMap()
        failure = IllegalArgumentException(secret)

        val log = run().log

        assertFalse(secret in log)
        assertFalse(secret in sent.single())
    }

    @Test
    fun `interruption is neither reported nor swallowed`() {
        telegramError = InterruptedException()

        assertThrows(InterruptedException::class.java) { run() }

        assertTrue(state.prices.isEmpty())
        assertEquals(ErrorLevel.NONE, state.errorLevel)
    }

    @Test
    fun `every date that was read is recorded, whatever its price`() {
        val expensive = cheap.copy(price = threshold + 1)
        fares = mapOf(today to expensive, tomorrow to null)

        run()

        assertEquals(listOf(today to expensive, tomorrow to null), recorded)
    }

    @Test
    fun `date that could not be read is not recorded`() {
        fares = mapOf(today to cheap)
        dateErrors = listOf(dateError)

        run()

        assertEquals(listOf(today), recorded.map { it.first })
    }

    @Test
    fun `storage failure does not affect alerts and is only logged`() {
        fares = mapOf(today to cheap, tomorrow to cheapTomorrow)
        storageError = IOException("đầy bộ nhớ")

        val log = run().log

        assertEquals(2, sent.size)
        assertEquals(setOf(today, tomorrow), state.prices.keys)
        assertEquals(ErrorLevel.NONE, state.errorLevel)
        assertTrue("không lưu được lịch sử giá" in log)
    }

    @Test
    fun `muted errors are only logged, fares are still sent`() {
        notifyErrors = false
        fares = mapOf(today to cheap)
        dateErrors = listOf(dateError)
        val partialLog = run().log
        failure = ScanException("Không mở được Be")
        val fullLog = run().log

        assertTrue(cheap.airline in sent.single())
        assertTrue(dateError in partialLog)
        assertTrue(failure!!.message!! in fullLog)
    }

    @Test
    fun `error that lasts until errors are unmuted is reported then`() {
        notifyErrors = false
        fares = emptyMap()
        failure = ScanException("Không mở được Be")
        run()
        assertTrue(sent.isEmpty())

        notifyErrors = true
        run()

        assertTrue(failure!!.message!! in sent.single())
    }

    @Test
    fun `recovery while muted is silent, also after unmuting`() {
        state.errorLevel = ErrorLevel.FULL
        notifyErrors = false
        fares = emptyMap()
        run()
        notifyErrors = true
        run()

        assertTrue(sent.isEmpty())
        assertEquals(ErrorLevel.NONE, state.errorLevel)
    }

    @Test
    fun `fare whose message failed while muted is retried next cycle`() {
        notifyErrors = false
        telegramError = offline
        assertTrue(offline.message!! in run().log)

        telegramError = null
        run()

        assertTrue(cheap.airline in sent.single())
    }

    @Test
    fun `finishes silently while muted`() {
        notifyErrors = false

        assertTrue(run(listOf(yesterday)).finished)

        assertTrue(sent.isEmpty())
    }

    @Test
    fun `finishes with one message once every date has passed`() {
        telegramError = offline
        assertFalse(run(listOf(yesterday)).finished)

        telegramError = null
        assertTrue(run(listOf(yesterday)).finished)

        assertEquals(1, sent.size)
        assertTrue(scannedDates.isEmpty())
    }
}
