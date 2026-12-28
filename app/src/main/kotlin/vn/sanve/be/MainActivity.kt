package vn.sanve.be

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.Chronometer
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : ServiceScreen() {
    private val settings by lazy { Settings(this) }
    private lateinit var firstDate: LocalDate
    private lateinit var lastDate: LocalDate
    private var showAllLog = false

    private val threshold get() = findViewById<EditText>(R.id.threshold)
    private val interval get() = findViewById<EditText>(R.id.interval)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val conditions = settings.conditions
        threshold.setText(formatNumber(conditions.threshold))
        interval.setText(conditions.intervalMinutes.toString())
        firstDate = savedInstanceState?.getString(FIRST_DATE)?.let(LocalDate::parse) ?: conditions.firstDate
        lastDate = savedInstanceState?.getString(LAST_DATE)?.let(LocalDate::parse) ?: conditions.lastDate
        showDates()

        onClick(R.id.toggle) { if (settings.watching) stop() else start() }
        onClick(R.id.check_now) { if (saveForChecking()) BeWatchService.instance?.checkNow() }
        onClick(R.id.read_trip) { if (saveForChecking()) BeWatchService.instance?.readTrip() }
        onClick(R.id.open_history) { startActivity(Intent(this, HistoryActivity::class.java)) }
        onClick(R.id.open_accessibility) { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        onClick(R.id.first_date) { pickDate(firstDate) { firstDate = it } }
        onClick(R.id.last_date) { pickDate(lastDate) { lastDate = it } }
        onClick(R.id.save, ::save)
        onClick(R.id.toggle_log) {
            showAllLog = !showAllLog
            showLog()
        }
    }

    override fun onResume() {
        super.onResume()
        // A focused text field would bring the keyboard back over the buttons.
        findViewById<View>(R.id.content).requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(FIRST_DATE, firstDate.toString())
        outState.putString(LAST_DATE, lastDate.toString())
    }

    override fun render() {
        val service = BeWatchService.instance
        val checking = service?.checking == true
        findViewById<TextView>(R.id.status).setText(
            when {
                service?.readingTrip == true -> R.string.status_reading_trip
                checking -> R.string.status_checking
                !settings.watching -> R.string.status_stopped
                service == null -> R.string.status_service_off
                else -> R.string.status_waiting
            },
        )
        showNextCheck(service?.nextCheckAt)
        findViewById<Button>(R.id.toggle).setText(if (settings.watching) R.string.stop else R.string.start)
        findViewById<Button>(R.id.check_now).isEnabled = !checking
        findViewById<Button>(R.id.read_trip).isEnabled = !checking
        findViewById<TextView>(R.id.trip).text = settings.trip.describe()
        with(findViewById<TextView>(R.id.trip_error)) {
            visibility = if (service?.tripError != null) View.VISIBLE else View.GONE
            text = getString(R.string.trip_error, service?.tripError)
        }
        findViewById<TextView>(R.id.service_status)
            .setText(if (service != null) R.string.service_on else R.string.service_off)
        findViewById<View>(R.id.restricted_hint).visibility = if (service != null) View.GONE else View.VISIBLE
        showLog()
    }

    private fun showLog() {
        val log = settings.log
        findViewById<TextView>(R.id.log).text = (if (showAllLog) log else log.take(SHORT_LOG_LINES))
            .joinToString("\n").ifEmpty { getString(R.string.log_empty) }
        with(findViewById<Button>(R.id.toggle_log)) {
            visibility = if (log.size > SHORT_LOG_LINES) View.VISIBLE else View.GONE
            setText(if (showAllLog) R.string.log_less else R.string.log_all)
        }
    }

    private fun showNextCheck(nextCheckAt: Long?) = with(findViewById<Chronometer>(R.id.next_check)) {
        visibility = if (nextCheckAt != null) View.VISIBLE else View.GONE
        if (nextCheckAt == null) {
            stop()
        } else {
            val time = formatTime(System.currentTimeMillis() + nextCheckAt - SystemClock.elapsedRealtime())
            format = getString(R.string.next_check, time)
            base = nextCheckAt
            start()
        }
    }

    private fun start() {
        if (saveForChecking()) BeWatchService.instance?.startWatching()
    }

    private fun stop() {
        BeWatchService.instance?.stopWatching() ?: run {
            settings.watching = false
            render()
        }
    }

    private fun save() {
        if (!saveConditions()) return
        BeWatchService.instance?.conditionsChanged()
        toast(getString(R.string.saved))
    }

    private fun saveForChecking(): Boolean {
        val error = when {
            BuildConfig.TELEGRAM_TOKEN.isEmpty() || BuildConfig.TELEGRAM_CHAT_ID.isEmpty() -> R.string.error_telegram_missing
            BeWatchService.instance == null -> R.string.error_service_off
            else -> return saveConditions()
        }
        toast(getString(error))
        return false
    }

    private fun saveConditions(): Boolean {
        val conditions = WatchConditions(
            threshold = parseNumber(threshold.text.toString()),
            intervalMinutes = parseNumber(interval.text.toString()),
            firstDate = firstDate,
            lastDate = lastDate,
        )
        conditions.error(LocalDate.now(VIETNAM))?.let {
            toast(it)
            return false
        }
        settings.conditions = conditions
        threshold.setText(formatNumber(conditions.threshold))
        return true
    }

    private fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit) {
        DatePickerDialog(this, { _, year, month, day ->
            onPicked(LocalDate.of(year, month + 1, day))
            showDates()
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    private fun showDates() {
        findViewById<Button>(R.id.first_date).text = firstDate.format(DATE)
        findViewById<Button>(R.id.last_date).text = lastDate.format(DATE)
    }

    private fun onClick(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { action() }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val FIRST_DATE = "firstDate"
        const val LAST_DATE = "lastDate"
        const val SHORT_LOG_LINES = 5
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
