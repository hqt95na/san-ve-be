package vn.sanve.be

import android.os.Bundle
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class HistoryActivity : ServiceScreen() {
    private var selected: LocalDate? = null
    private val conditions get() = Settings(this).conditions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        selected = (savedInstanceState?.getString(SELECTED) ?: intent.getStringExtra(DATE))?.let(LocalDate::parse)
        onClick(R.id.back, ::finish)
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
        show(R.id.summary, shown != null)
        show(R.id.history, shown != null)
        if (shown == null) return
        val isNew = findViewById<LinearLayout>(R.id.dates).childCount == 0 || selected != shown.date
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
            chip.text = getString(R.string.date_chip, history.date.format(DAY), fareRow(history, conditions, System.currentTimeMillis()).fare)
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
        setText(R.id.date, getString(R.string.cheapest_on, "${weekday(shown.date).lowercase()}, ${shown.date.format(DATE_LONG)}"))
        val fare = fareRow(shown, conditions, System.currentTimeMillis())
        setText(R.id.price, fare.fare)
        val flight = shown.current
        findViewById<TextView>(R.id.price).setTextColor(getColor(if (fare.isBargain) R.color.bargain else R.color.on_hero))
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
        if (hasPrices) findViewById<PriceChartView>(R.id.chart).show(shown, conditions.threshold)
    }

    private fun showChanges(shown: DateHistory) {
        val list = findViewById<LinearLayout>(R.id.changes)
        list.removeAllViews()
        shown.changes.asReversed().forEach { change ->
            val row = layoutInflater.inflate(R.layout.change_row, list, false)
            val flight = change.record.flight
            row.contentDescription = change.describe()
            row.findViewById<TextView>(R.id.kind).text = change.kind.label
            row.findViewById<TextView>(R.id.detail).text = change.detail()
            row.findViewById<TextView>(R.id.change_price).text = flight?.let { formatPrice(it.price) }
            list.addView(row)
        }
    }

    companion object {
        /** The flight date to open, as an ISO date. */
        const val DATE = "date"
        private const val SELECTED = "selected"
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
        private val DATE_LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
