package vn.sanve.be.core

import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit.DAYS
import kotlin.math.abs

sealed interface Clickable {
    data object TravelTile : Clickable
    data object PlaneTab : Clickable
    data object SearchButton : Clickable
    data class Date(val day: Int, val month: Int) : Clickable
}

interface BeDevice {
    fun openBe()

    /** null when Be is not in the foreground. */
    fun snapshot(): List<UiNode>?
    fun click(target: Clickable): Boolean
    fun back()
    fun sleep(ms: Long)
    fun now(): Long
}

class ScanException(message: String) : Exception(message)

/** Fails one date only; the scan goes on with the others. */
private class DateException(message: String) : Exception(message)

class FareScanner(private val device: BeDevice, private val trip: Trip) {

    /**
     * Calls [onDate] as soon as a date is read, with null when it has no flights.
     * Returns one message for each date that could not be read.
     */
    fun scan(dates: List<LocalDate>, onDate: (date: LocalDate, cheapest: Flight?) -> Unit): List<String> {
        openResults()
        val errors = mutableListOf<String>()
        dates.forEach { date ->
            try {
                selectDate(date)
                onDate(date, awaitFares(date).minWithOrNull(compareBy({ it.price }, { it.departure }, { it.airline })))
            } catch (e: DateException) {
                errors += "Ngày ${date.display()}: ${e.message}"
            }
        }
        return errors
    }

    /** The trip of the last search in Be, whatever the scanner's own trip is. */
    fun readTrip(): Trip {
        openResults()
        val screen = await("Không đọc được chặng trên trang kết quả của Be") { it.header?.route.orEmpty().contains(" - ") }
        return screen.header!!.let { Trip(it.route, it.passengers) }
    }

    private fun openResults() {
        device.openBe()
        goToForm()
        search()
    }

    private fun goToForm() {
        repeat(MAX_BACKS + 1) { attempt ->
            val notOpen = if (attempt == 0) BE_NOT_OPEN else FORM_NOT_REACHED
            // OTHER may just be Be still starting, so give it time before pressing back.
            val screen = poll(START_TIMEOUT_MS, notOpen) { it.kind != ScreenKind.OTHER }
            when (screen?.kind) {
                ScreenKind.FORM -> return
                ScreenKind.HOME -> {
                    clickOrFail(Clickable.TravelTile)
                    await("Không mở được mục Vé đi lại") { it.kind == ScreenKind.FORM }
                    return
                }
                else -> if (attempt < MAX_BACKS) {
                    device.back()
                    device.sleep(SETTLE_MS)
                }
            }
        }
        throw ScanException(FORM_NOT_REACHED)
    }

    private fun search() {
        if (!currentScreen().hasSearchButton) {
            clickOrFail(Clickable.PlaneTab)
            await("Không thấy nút Tìm vé máy bay") { it.hasSearchButton }
        }
        clickOrFail(Clickable.SearchButton)
        await("Không mở được trang kết quả") { it.header != null }
    }

    private fun selectDate(date: LocalDate) {
        var clicked: LocalDate? = null
        repeat(MAX_HOPS + 1) { hop ->
            val screen = poll(TIMEOUT_MS) {
                val shown = it.checkedHeader()?.date
                !it.hasCoachMark && shown != null && (clicked == null || shown == clicked) &&
                    (shown == date || it.nextTab(shown, date) != null)
            } ?: throw DateException(TAB_NOT_REACHED)
            val shown = screen.header!!.date
            if (shown == date) return
            if (hop < MAX_HOPS) {
                val next = screen.nextTab(shown, date)!!
                if (!click(Clickable.Date(next.dayOfMonth, next.monthValue))) throw DateException(TAB_NOT_REACHED)
                clicked = next
            }
        }
        throw DateException(TAB_NOT_REACHED)
    }

    /** The visible tab nearest to [target], when it is nearer than the date being [shown]. */
    private fun BeScreen.nextTab(shown: LocalDate, target: LocalDate): LocalDate? =
        tabs.map { it.nearestTo(target) }
            .minByOrNull { daysBetween(it, target) }
            ?.takeIf { daysBetween(it, target) < daysBetween(shown, target) }

    private fun DateTab.nearestTo(target: LocalDate): LocalDate =
        (-1..1).map { MonthDay.of(month, day).atYear(target.year + it) }
            .minBy { daysBetween(it, target) }

    private fun awaitFares(date: LocalDate): List<Flight> {
        var stable: List<Flight>? = null
        var stableSince = 0L
        var failure = FARES_NOT_LOADED
        poll(TIMEOUT_MS) { screen ->
            failure = FARES_NOT_LOADED
            val flights = try {
                screen.readyFlights(date)
            } catch (e: IllegalStateException) {
                // May be a lingering card of the previous date, so only report it if it stays.
                failure = e.message!!
                null
            }
            // Old cards can linger with the same lowest fare as the new tab, so matching the tab once is not proof.
            if (flights != stable) {
                stable = flights
                stableSince = device.now()
            }
            flights != null && device.now() - stableSince >= STABLE_MS
        } ?: throw DateException(failure)
        return stable!!
    }

    /** null until the screen consistently shows [date]; empty when the date has no flights. */
    private fun BeScreen.readyFlights(date: LocalDate): List<Flight>? {
        val status = tabs.find { it.day == date.dayOfMonth && it.month == date.monthValue }?.status
        if (hasCoachMark || checkedHeader()?.date != date || status == null) return null
        if (status == NO_FLIGHTS) return if (isEmpty) emptyList() else null
        val tabThousands = TAB_PRICE.matchEntire(status)?.groupValues?.get(1)?.replace(".", "")?.toLong() ?: return null
        return flights(date).takeIf { flights -> flights.minOfOrNull { it.price / 1000 } == tabThousands }
    }

    private fun BeScreen.checkedHeader(): ResultsHeader? = header?.also {
        val shown = Trip(it.route, it.passengers)
        if (shown != trip) {
            throw ScanException(
                "Be đang tìm ${shown.describe()}, nhưng app đang canh ${trip.describe()}. " +
                    "Hãy tìm lại trong Be, hoặc bấm Lấy chặng từ Be trong app",
            )
        }
    }

    private fun clickOrFail(target: Clickable) {
        if (!click(target)) throw ScanException("Không bấm được $target")
    }

    private fun click(target: Clickable): Boolean {
        val deadline = device.now() + TIMEOUT_MS
        while (true) {
            currentScreen()
            if (device.click(target)) return true
            if (device.now() >= deadline) return false
            device.sleep(POLL_MS)
        }
    }

    private fun await(failure: String, condition: (BeScreen) -> Boolean): BeScreen =
        poll(TIMEOUT_MS, condition = condition) ?: throw ScanException(failure)

    private fun poll(
        timeout: Long,
        notOpen: String = BE_NOT_OPEN,
        condition: (BeScreen) -> Boolean,
    ): BeScreen? {
        val deadline = device.now() + timeout
        while (true) {
            val screen = currentScreen(notOpen)
            if (condition(screen)) return screen
            if (device.now() >= deadline) return null
            device.sleep(POLL_MS)
        }
    }

    private fun currentScreen(notOpen: String = BE_NOT_OPEN): BeScreen {
        val deadline = device.now() + TIMEOUT_MS
        while (true) {
            device.snapshot()?.let { return BeScreen(it) }
            if (device.now() >= deadline) throw ScanException(notOpen)
            device.sleep(POLL_MS)
        }
    }

    private fun daysBetween(a: LocalDate, b: LocalDate) = abs(DAYS.between(a, b))

    private fun LocalDate.display() = format(DISPLAY_DATE)

    private companion object {
        const val NO_FLIGHTS = "--"
        const val BE_NOT_OPEN = "Không mở được Be, hoặc Be đang bị hộp thoại khác che"
        const val FORM_NOT_REACHED = "Không về được trang tìm vé của Be (có thể đã bị đăng xuất)"
        const val TAB_NOT_REACHED = "Không tới được tab ngày này"
        const val FARES_NOT_LOADED = "Giá tải quá lâu hoặc không khớp giá trên tab"
        const val MAX_BACKS = 5
        const val MAX_HOPS = 30
        const val POLL_MS = 400L
        const val SETTLE_MS = 1_000L
        const val STABLE_MS = 3_000L
        const val START_TIMEOUT_MS = 10_000L
        const val TIMEOUT_MS = 25_000L
        val TAB_PRICE = Regex("""(\d{1,3}(?:\.\d{3})*)k""")
        val DISPLAY_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
