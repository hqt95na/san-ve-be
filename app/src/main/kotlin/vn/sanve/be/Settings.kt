package vn.sanve.be

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.sanve.be.core.Trip

val VIETNAM: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

class Settings(context: Context) : WatchState {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val notifiedPrefs = context.getSharedPreferences("notified", Context.MODE_PRIVATE)

    init {
        // Left behind by the first version, which kept the Telegram settings here and prices by flight.
        prefs.edit().remove("token").remove("chatId").apply()
        if (notifiedPrefs.all.keys.any { '|' in it }) notifiedPrefs.edit().clear().apply()
    }

    var conditions: WatchConditions
        get() = WatchConditions(
            threshold = prefs.getLong("threshold", 4_500_000),
            intervalMinutes = prefs.getLong("intervalMinutes", 30),
            firstDate = LocalDate.parse(prefs.getString("firstDate", "2027-01-29")),
            lastDate = LocalDate.parse(prefs.getString("lastDate", "2027-02-01")),
            notifyErrors = prefs.getBoolean("notifyErrors", false),
        )
        set(value) {
            if (value.threshold != conditions.threshold) notifiedPrefs.edit().clear().apply()
            prefs.edit()
                .putLong("threshold", value.threshold)
                .putLong("intervalMinutes", value.intervalMinutes)
                .putString("firstDate", value.firstDate.toString())
                .putString("lastDate", value.lastDate.toString())
                .putBoolean("notifyErrors", value.notifyErrors)
                .apply()
        }

    var trip: Trip
        get() = Trip(
            prefs.getString("route", Trip.DEFAULT.route)!!,
            prefs.getInt("passengers", Trip.DEFAULT.passengers),
        )
        set(value) {
            if (value != trip) {
                notifiedPrefs.edit().clear().apply()
                errorLevel = ErrorLevel.NONE
            }
            prefs.edit().putString("route", value.route).putInt("passengers", value.passengers).apply()
        }

    var watching: Boolean
        get() = prefs.getBoolean("watching", false)
        set(value) = prefs.edit().putBoolean("watching", value).apply()

    override var errorLevel: ErrorLevel
        get() = ErrorLevel.valueOf(prefs.getString("errorLevel", ErrorLevel.NONE.name)!!)
        set(value) = prefs.edit().putString("errorLevel", value.name).apply()

    override fun notifiedPrice(date: LocalDate): Long? =
        notifiedPrefs.getLong(date.toString(), 0).takeIf { it > 0 }

    override fun setNotifiedPrice(date: LocalDate, price: Long?) {
        val editor = notifiedPrefs.edit()
        if (price == null) editor.remove(date.toString()) else editor.putLong(date.toString(), price)
        editor.apply()
    }

    /** Newest first. */
    val log: List<String>
        get() = prefs.getString("log", "")!!.lines().filter { it.isNotEmpty() }

    fun addLog(text: String) {
        val line = "${LocalDateTime.now(VIETNAM).format(LOG_TIME)}  ${text.replace('\n', ' ')}"
        prefs.edit().putString("log", (listOf(line) + log).take(MAX_LOG_LINES).joinToString("\n")).apply()
    }

    private companion object {
        const val MAX_LOG_LINES = 50
        val LOG_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")
    }
}
