package vn.sanve.be

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.window.OnBackInvokedDispatcher
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class ConditionsActivity : ServiceScreen() {
    private val settings by lazy { Settings(this) }
    private lateinit var firstDate: LocalDate
    private lateinit var lastDate: LocalDate

    private val threshold get() = findViewById<EditText>(R.id.threshold)
    private val interval get() = findViewById<EditText>(R.id.interval)
    private val notifyErrors get() = findViewById<Switch>(R.id.notify_errors)

    private val edited
        get() = WatchConditions(
            threshold = parseNumber(threshold.text.toString()),
            intervalMinutes = parseNumber(interval.text.toString()),
            firstDate = firstDate,
            lastDate = lastDate,
            notifyErrors = notifyErrors.isChecked,
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_conditions)

        val conditions = settings.conditions
        threshold.setText(formatNumber(conditions.threshold))
        interval.setText(conditions.intervalMinutes.toString())
        notifyErrors.isChecked = conditions.notifyErrors
        firstDate = savedInstanceState?.getString(FIRST_DATE)?.let(LocalDate::parse) ?: conditions.firstDate
        lastDate = savedInstanceState?.getString(LAST_DATE)?.let(LocalDate::parse) ?: conditions.lastDate
        showDates()

        onClick(R.id.back, ::leave)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::leave)
        onClick(R.id.first_date) { pickDate(firstDate) { firstDate = it } }
        onClick(R.id.last_date) { pickDate(lastDate) { lastDate = it } }
        onClick(R.id.read_trip, ::readTrip)
        onClick(R.id.open_accessibility, ::openAccessibilitySettings)
        onClick(R.id.save) {
            if (save()) {
                toast(getString(R.string.saved))
                finish()
            }
        }
        threshold.setOnFocusChangeListener { _, focused ->
            if (!focused) threshold.setText(formatNumber(edited.threshold))
        }
    }

    override fun onResume() {
        super.onResume()
        // A focused text field would bring up the keyboard at once.
        findViewById<View>(R.id.content).requestFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(FIRST_DATE, firstDate.toString())
        outState.putString(LAST_DATE, lastDate.toString())
    }

    override fun render() {
        setText(R.id.trip, settings.trip.describe())
        findViewById<Button>(R.id.read_trip).isEnabled = BeWatchService.instance?.checking != true
    }

    private fun save(): Boolean {
        val conditions = edited
        conditions.error(LocalDate.now(VIETNAM))?.let {
            toast(it)
            return false
        }
        settings.conditions = conditions
        BeWatchService.instance?.conditionsChanged()
        return true
    }

    private fun readTrip() {
        val problem = checkingProblem()
        if (problem != null) toast(problem) else if (save()) BeWatchService.instance?.readTrip()
    }

    private fun leave() {
        if (edited == settings.conditions) return finish()
        AlertDialog.Builder(this)
            .setTitle(R.string.discard_title)
            .setPositiveButton(R.string.discard) { _, _ -> finish() }
            .setNegativeButton(R.string.keep_editing, null)
            .create()
            .showOnSurface()
    }

    private fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit) {
        DatePickerDialog(this, { _, year, month, day ->
            onPicked(LocalDate.of(year, month + 1, day))
            showDates()
        }, current.year, current.monthValue - 1, current.dayOfMonth).showOnSurface()
    }

    /** The system background takes its colour from the wallpaper. */
    private fun AlertDialog.showOnSurface() {
        window!!.setBackgroundDrawableResource(R.drawable.dialog)
        show()
    }

    private fun showDates() {
        setText(R.id.first_date, firstDate.format(DATE))
        setText(R.id.last_date, lastDate.format(DATE))
    }

    private companion object {
        const val FIRST_DATE = "firstDate"
        const val LAST_DATE = "lastDate"
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    }
}
