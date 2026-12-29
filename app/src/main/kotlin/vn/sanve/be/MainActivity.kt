package vn.sanve.be

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.Button
import android.widget.Chronometer
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : ServiceScreen() {
    private val settings by lazy { Settings(this) }
    private var showAllLog = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        onClick(R.id.toggle) { if (settings.watching) stop() else if (canCheck()) BeWatchService.instance?.startWatching() }
        onClick(R.id.check_now) { if (canCheck()) BeWatchService.instance?.checkNow() }
        onClick(R.id.edit_conditions) { startActivity(Intent(this, ConditionsActivity::class.java)) }
        onClick(R.id.open_history) { startActivity(Intent(this, HistoryActivity::class.java)) }
        onClick(R.id.open_accessibility, ::openAccessibilitySettings)
        onClick(R.id.toggle_log) {
            showAllLog = !showAllLog
            showLog()
        }
        findViewById<Chronometer>(R.id.next_check).setOnChronometerTickListener { showProgress() }
    }

    override fun render() {
        val service = BeWatchService.instance
        val checking = service?.checking == true
        val watching = settings.watching
        val trip = settings.trip
        setText(R.id.origin, trip.origin)
        setText(R.id.destination, trip.destination)
        findViewById<LinearLayout>(R.id.trip).contentDescription = trip.describe()
        findViewById<TextView>(R.id.status).setText(
            when {
                service?.readingTrip == true -> R.string.status_reading_trip
                checking -> R.string.status_checking
                !watching -> R.string.status_stopped
                service == null -> R.string.status_service_off
                service.pausedMs != null -> R.string.status_offline
                else -> R.string.status_waiting
            },
        )
        showNextCheck(service?.nextCheckAt, service?.pausedMs)
        showProgress()
        with(findViewById<Button>(R.id.toggle)) {
            setText(if (watching) R.string.stop else R.string.start)
            setBackgroundResource(if (watching) R.drawable.button_hero else R.drawable.button_hero_solid)
            setTextColor(getColorStateList(if (watching) R.color.button_hero_text else R.color.button_hero_solid_text))
        }
        findViewById<Button>(R.id.check_now).isEnabled = !checking
        show(R.id.keep_unlocked, watching)
        show(R.id.service_off, service == null)
        show(R.id.trip_error, service?.tripError != null)
        setText(R.id.trip_error, getString(R.string.trip_error, service?.tripError))
        showFares()
        showLog()
    }

    private fun showFares() {
        val conditions = settings.conditions
        val trip = settings.trip
        setText(R.id.summary, getString(R.string.summary, trip.passengers, formatPrice(conditions.threshold)))
        val histories = PriceHistory.of(filesDir, trip).dates().associateBy { it.date }
        val list = findViewById<LinearLayout>(R.id.fares)
        list.removeAllViews()
        val upcoming = conditions.dates.filter { it >= LocalDate.now(VIETNAM) }
        upcoming.forEach { addFare(list, it, histories[it], conditions) }
        val lastRead = upcoming.mapNotNull { histories[it]?.lastReadAt }.maxOrNull()
        show(R.id.last_read, lastRead != null)
        if (lastRead != null) setText(R.id.last_read, getString(R.string.last_read, formatTime(lastRead)))
    }

    private fun addFare(list: LinearLayout, date: LocalDate, history: DateHistory?, conditions: WatchConditions) {
        val content = fareRow(history, conditions, System.currentTimeMillis())
        val row = layoutInflater.inflate(R.layout.fare_row, list, false)
        val fare = row.findViewById<TextView>(R.id.fare)
        val detail = row.findViewById<TextView>(R.id.detail)
        val day = row.findViewById<TextView>(R.id.day)
        val weekday = row.findViewById<TextView>(R.id.weekday)
        day.text = date.format(DAY)
        weekday.text = weekday(date)
        fare.text = content.fare
        fare.setTypeface(fare.typeface, if (content.hasFare) Typeface.BOLD else Typeface.NORMAL)
        if (!content.hasFare) fare.setTextColor(getColor(R.color.text_secondary))
        detail.text = content.detail
        detail.visibleIf(content.detail != null)
        val chevron = row.findViewById<ImageView>(R.id.chevron)
        chevron.visibleIf(history != null)
        if (content.isBargain) {
            row.setBackgroundResource(R.drawable.row_bargain)
            listOf(day, weekday, fare, detail).forEach { it.setTextColor(getColor(R.color.on_bargain)) }
            chevron.setColorFilter(getColor(R.color.on_bargain))
        }
        if (history != null) {
            row.setOnClickListener {
                startActivity(Intent(this, HistoryActivity::class.java).putExtra(HistoryActivity.DATE, date.toString()))
            }
        }
        list.addView(row)
    }

    private fun showLog() {
        val log = settings.log
        setText(
            R.id.log,
            (if (showAllLog) log else log.take(SHORT_LOG_LINES)).joinToString("\n").ifEmpty { getString(R.string.log_empty) },
        )
        show(R.id.toggle_log, log.size > SHORT_LOG_LINES)
        findViewById<Button>(R.id.toggle_log).setText(if (showAllLog) R.string.log_less else R.string.log_all)
    }

    private fun showNextCheck(nextCheckAt: Long?, pausedMs: Long?) = with(findViewById<Chronometer>(R.id.next_check)) {
        visibleIf(nextCheckAt != null || pausedMs != null)
        if (nextCheckAt == null) {
            stop()
            if (pausedMs != null) text = getString(R.string.paused, DateUtils.formatElapsedTime(pausedMs / 1000))
        } else {
            val time = formatTime(System.currentTimeMillis() + nextCheckAt - SystemClock.elapsedRealtime())
            format = getString(R.string.next_check, time)
            base = nextCheckAt
            start()
        }
    }

    private fun showProgress() {
        val service = BeWatchService.instance
        val remainingMs = service?.pausedMs ?: service?.nextCheckAt?.let { it - SystemClock.elapsedRealtime() }
        findViewById<FlightPathView>(R.id.path).progress = when {
            service?.checking == true -> 1f
            remainingMs == null -> 0f
            else -> 1 - remainingMs / (settings.conditions.intervalMinutes * 60_000f)
        }
    }

    private fun stop() {
        BeWatchService.instance?.stopWatching() ?: run {
            settings.watching = false
            render()
        }
    }

    private fun canCheck(): Boolean {
        val error = checkingProblem() ?: settings.conditions.error(LocalDate.now(VIETNAM)) ?: return true
        toast(error)
        return false
    }

    private companion object {
        const val SHORT_LOG_LINES = 5
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
    }
}
