package vn.sanve.be.core

import java.time.LocalDate

class FakeBe(private val flightsByDate: Map<LocalDate, List<Flight>>, private var selected: LocalDate) : BeDevice {
    enum class Page { HOME, FORM, RESULTS, LOGIN }

    var page = Page.HOME
    var planeTabSelected = true
    var route = "Hồ Chí Minh - Vinh"
    var passengers = 2
    var knownTabs = mutableSetOf<LocalDate>()
    var cardDelay = 1_000L
    var tabPriceDelay: Long? = null
    var looksEmptyFor = 0L
    var ignoresTabClicks = false
    var tabsStuckAround: LocalDate? = null
    var leavesOnBack = false
    val unreachableTabs = mutableSetOf<LocalDate>()
    val wrongTabPrices = mutableSetOf<LocalDate>()
    var coachMarkUntil = 0L
    var foregroundFrom = 0L
    var onSleep: () -> Unit = {}

    val clicks = mutableListOf<Clickable>()
    var backs = 0
        private set
    private var clock = 0L
    private var previous = selected
    private var selectedAt = 0L

    override fun openBe() = Unit

    override fun snapshot(): List<UiNode>? {
        if (clock < foregroundFrom || (leavesOnBack && backs > 0)) return null
        return when (page) {
            Page.HOME -> listOf("Bạn muốn đi tới đâu?", "Vé đi lại")
            Page.FORM -> listOf("Vé đi lại", "Xe\u00a0khách", "Máy\u00a0bay") +
                if (planeTabSelected) "Tìm vé máy bay" else "Tìm vé xe khách"
            Page.RESULTS -> if (clock < coachMarkUntil) listOf(COACH_MARK) else resultLabels()
            Page.LOGIN -> listOf("Đăng nhập")
        }.map(::node)
    }

    override fun click(target: Clickable): Boolean {
        clicks += target
        when (target) {
            Clickable.TravelTile -> page = Page.FORM
            Clickable.PlaneTab -> planeTabSelected = true
            Clickable.SearchButton -> {
                page = Page.RESULTS
                select(selected)
            }
            is Clickable.Date -> {
                val date = visibleDates().find { it.dayOfMonth == target.day && it.monthValue == target.month }
                    ?.takeIf { it !in unreachableTabs }
                    ?: return false
                if (!ignoresTabClicks) select(date)
            }
        }
        return true
    }

    override fun back() {
        backs++
        page = when (page) {
            Page.RESULTS -> Page.FORM
            Page.FORM -> Page.HOME
            else -> page
        }
    }

    override fun sleep(ms: Long) {
        clock += ms
        onSleep()
    }

    override fun now() = clock

    fun select(date: LocalDate) {
        previous = selected
        selected = date
        selectedAt = clock
    }

    private fun flightsOn(date: LocalDate) = flightsByDate[date].orEmpty()

    private fun visibleDates() = (-2L..2L).map((tabsStuckAround ?: selected)::plusDays)

    private fun resultLabels(): List<String> {
        val cardsArrived = clock >= selectedAt + cardDelay
        if (clock >= selectedAt + (tabPriceDelay ?: cardDelay)) knownTabs += selected
        val cards = if (looksEmpty(selected)) emptyList() else flightsOn(if (cardsArrived) selected else previous)
        return listOf(route, "%02d/%02d/%d • %d Hành khách".format(
            selected.dayOfMonth, selected.monthValue, selected.year, passengers,
        )) + visibleDates().map(::tabLabel) + cards.map(::cardLabel).ifEmpty { listOf("Không có chuyến bay") }
    }

    private fun looksEmpty(date: LocalDate) = date == selected && clock < selectedAt + looksEmptyFor

    private fun tabLabel(date: LocalDate): String {
        val status = when {
            looksEmpty(date) -> "--"
            date !in knownTabs -> "Xem"
            flightsOn(date).isEmpty() -> "--"
            date in wrongTabPrices -> "1.000k"
            else -> grouped(flightsOn(date).minOf { it.price } / 1000) + "k"
        }
        return "T5, %02d/%02d\n%s".format(date.dayOfMonth, date.monthValue, status)
    }

    private fun cardLabel(flight: Flight) = listOf(
        flight.departure, "SGN", "1h40ph", "Bay thẳng", flight.arrival, "VII",
        grouped(flight.price) + "₫/vé", flight.airline, "Ví Trả Sau - Giảm 100K đơn từ 2 Triệu",
    ).joinToString("\n")

    private fun grouped(number: Long) = number.toString().reversed().chunked(3).joinToString(".").reversed()

    private companion object {
        const val COACH_MARK = "Bạn có thể theo dõi giá chặng bay tại đây"
    }
}
