package vn.sanve.be

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class HistoryActivity : ServiceScreen() {
    private var selected: LocalDate? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        selected = savedInstanceState?.getString(SELECTED)?.let(LocalDate::parse)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SELECTED, selected?.toString())
    }

    override fun render() {
        val trip = Settings(this).trip
        setText(R.id.trip, trip.describe())
        val dates = PriceHistory.of(filesDir, trip).dates()
        val shown = dates.find { it.date == selected } ?: dates.opening(LocalDate.now(VIETNAM))
        show(R.id.empty, shown == null)
        show(R.id.history, shown != null)
        if (shown == null) return
        val isNew = selected != shown.date
        selected = shown.date
        showDates(dates, shown, scrollToSelected = isNew)
        showSummary(shown)
        showChart(shown)
        showChanges(shown)
    }

    private fun showDates(dates: List<DateHistory>, shown: DateHistory, scrollToSelected: Boolean) {
        val row = findViewById<LinearLayout>(R.id.dates)
        row.removeAllViews()
        dates.forEach { history ->
            val chip = layoutInflater.inflate(R.layout.date_chip, row, false) as Button
            chip.text = getString(R.string.date_chip, history.date.format(DAY), priceOrNone(history))
            chip.isSelected = history == shown
            chip.setOnClickListener {
                selected = history.date
                render()
            }
            row.addView(chip)
            if (chip.isSelected && scrollToSelected) {
                row.post { findViewById<HorizontalScrollView>(R.id.dates_scroll).scrollTo(chip.left, 0) }
            }
        }
    }

    private fun showSummary(shown: DateHistory) {
        setText(R.id.date, getString(R.string.cheapest_on, shown.date.format(DATE)))
        setText(R.id.price, priceOrNone(shown))
        val flight = shown.current
        show(R.id.flight, flight != null)
        if (flight != null) setText(R.id.flight, "${flight.departure} → ${flight.arrival}, ${flight.airline}")
        val lowest = shown.lowest
        show(R.id.lowest, lowest != null)
        if (lowest != null) {
            setText(R.id.lowest, getString(R.string.lowest, formatPrice(lowest.flight!!.price), formatTime(lowest.checkedAt)))
        }
        setText(R.id.last_check, getString(R.string.last_check, formatTime(shown.lastReadAt)))
    }

    private fun showChart(shown: DateHistory) {
        val hasPrices = shown.lowest != null
        show(R.id.chart, hasPrices)
        show(R.id.chart_empty, !hasPrices)
        if (hasPrices) findViewById<PriceChartView>(R.id.chart).show(shown, Settings(this).conditions.threshold)
    }

    private fun showChanges(shown: DateHistory) {
        val list = findViewById<LinearLayout>(R.id.changes)
        list.removeAllViews()
        shown.changes.asReversed().forEach { change ->
            val row = layoutInflater.inflate(R.layout.change_row, list, false) as TextView
            // Lets a long line break only between its parts, which are two spaces apart.
            row.text = change.describe().replace(SINGLE_SPACE, "\u00a0")
            list.addView(row)
        }
    }

    private fun priceOrNone(history: DateHistory) =
        history.current?.let { formatPrice(it.price) } ?: getString(R.string.no_fare)

    private fun setText(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    private fun show(id: Int, visible: Boolean) {
        findViewById<View>(id).visibility = if (visible) View.VISIBLE else View.GONE
    }

    private companion object {
        const val SELECTED = "selected"
        val SINGLE_SPACE = Regex("(?<! ) (?! )")
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
