package vn.sanve.be.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter

class BeScreen(val nodes: List<UiNode>) {
    private val labels = nodes.map { it.label.replace('\u00a0', ' ').trim() }.filter { it.isNotEmpty() }

    val header: ResultsHeader? = labels.withIndex().firstNotNullOfOrNull { (index, label) ->
        HEADER.matchEntire(label)?.let { match ->
            val (date, passengers) = match.destructured
            ResultsHeader(
                route = labels.getOrElse(index - 1) { "" },
                date = LocalDate.parse(date, DATE_FORMAT),
                passengers = passengers.toInt(),
            )
        }
    }

    val hasSearchButton: Boolean = "Tìm vé máy bay" in labels

    val kind: ScreenKind = when {
        header != null -> ScreenKind.RESULTS
        "Bạn muốn đi tới đâu?" in labels -> ScreenKind.HOME
        hasSearchButton || ("Vé đi lại" in labels && "Máy bay" in labels) -> ScreenKind.FORM
        else -> ScreenKind.OTHER
    }

    val tabs: List<DateTab> = labels.mapNotNull { label ->
        TAB.matchEntire(label)?.let { match ->
            val (day, month, status) = match.destructured
            DateTab(day.toInt(), month.toInt(), status.trim())
        }
    }

    val isEmpty: Boolean = "Không có chuyến bay" in labels

    val hasCoachMark: Boolean = labels.any { "Bạn có thể theo dõi giá chặng bay tại đây" in it }

    fun flights(date: LocalDate): List<Flight> =
        labels.filter { PRICE_UNIT in it }.map { parseCard(it, date) }

    private fun parseCard(label: String, date: LocalDate): Flight {
        val lines = label.lines().map { it.trim() }
        val priceIndex = lines.indexOfFirst { PRICE_UNIT in it }
        val price = PRICE.matchEntire(lines[priceIndex])?.groupValues?.get(1)?.replace(".", "")?.toLong()
        val times = lines.take(priceIndex).mapNotNull { TIME.find(it)?.value }
        val airline = lines.getOrNull(priceIndex + 1)
        check(price != null && times.size == 2 && !airline.isNullOrEmpty()) {
            "Không đọc được thẻ chuyến bay: ${lines.joinToString(" | ")}"
        }
        return Flight(date, times[0], times[1], airline, price)
    }

    private companion object {
        const val PRICE_UNIT = "₫/vé"
        val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val HEADER = Regex("""(\d{2}/\d{2}/\d{4}) • (\d+) Hành khách""")
        val TAB = Regex("""(?:T[2-7]|CN), (\d{2})/(\d{2})\n(.+)""")
        val PRICE = Regex("""(\d{1,3}(?:\.\d{3})+)₫/vé""")
        val TIME = Regex("""^\d{2}:\d{2}""")
    }
}
