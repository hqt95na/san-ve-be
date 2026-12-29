package vn.sanve.be

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import vn.sanve.be.core.FareScanner
import vn.sanve.be.core.ScanException
import vn.sanve.be.core.Trip

/** Everything except [runCycle], [check] and [runReadTrip] runs on the main thread. */
class BeWatchService : AccessibilityService() {

    private class Session(val repeating: Boolean) {
        @Volatile var active = true
        var task: Future<*>? = null
    }

    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val settings by lazy { Settings(this) }
    private val wakeLocks by lazy { createWakeLocks() }
    private var session: Session? = null
    private var overlay: View? = null
    private var lastCheckAt = 0L

    /** Be is being driven, for a check or to read the trip. */
    var checking = false
        private set

    var readingTrip = false
        private set

    /** Why the trip could not be read the last time, or null. */
    var tripError: String? = null
        private set

    /** In elapsedRealtime, or null when no check is waiting or the countdown is paused. */
    var nextCheckAt: Long? = null
        private set

    /** Time left until the next check, frozen while there is no internet; null when not paused. */
    var pausedMs: Long? = null
        private set

    var online = false
        private set

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            onlineChanged(hasInternet(capabilities))

        override fun onLost(network: Network) = onlineChanged(false)
    }

    override fun onCreate() {
        super.onCreate()
        val connectivity = getSystemService(ConnectivityManager::class.java)
        online = hasInternet(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
        connectivity.registerDefaultNetworkCallback(networkCallback, Handler(Looper.getMainLooper()))
    }

    override fun onServiceConnected() {
        instance = this
        if (settings.watching) begin(repeating = true)
        onChange?.invoke()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent): Boolean {
        shutDown()
        return false
    }

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        shutDown()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun shutDown() {
        end()
        if (instance === this) instance = null
        onChange?.invoke()
    }

    fun startWatching() {
        settings.watching = true
        settings.errorLevel = ErrorLevel.NONE
        settings.addLog("Bắt đầu canh")
        begin(repeating = true)
    }

    fun stopWatching() {
        settings.watching = false
        settings.addLog("Đã dừng")
        end()
        onChange?.invoke()
    }

    fun checkNow() {
        if (checking) return
        begin(repeating = settings.watching)
    }

    fun readTrip() {
        if (checking) return
        begin(repeating = settings.watching, readTrip = true)
    }

    @SuppressLint("WakelockTimeout") // Held for as long as the owner keeps watching; end() releases it.
    private fun begin(repeating: Boolean, readTrip: Boolean = false) {
        end()
        tripError = null
        val session = Session(repeating)
        this.session = session
        wakeLocks.forEach { it.acquire() }
        // Only when the service itself starts; the screens refuse to start a check without internet.
        if (online) startCycle(session, readTrip) else schedule(session, 0)
    }

    private fun onlineChanged(value: Boolean) {
        if (value == online) return
        online = value
        val waitingMs = pausedMs ?: nextCheckAt?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0) }
        session?.let { if (waitingMs != null) schedule(it, waitingMs) }
        onChange?.invoke()
    }

    private fun hasInternet(capabilities: NetworkCapabilities?) =
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    /** Applies a new interval to the check that is already waiting. */
    fun conditionsChanged() {
        val session = session ?: return
        if (!checking) scheduleNext(session)
        onChange?.invoke()
    }

    private fun scheduleNext(session: Session, atLeastMs: Long = 0) {
        val delayMs = settings.conditions.delayMs(SystemClock.elapsedRealtime() - lastCheckAt)
        schedule(session, maxOf(delayMs, atLeastMs))
    }

    private fun schedule(session: Session, delayMs: Long) {
        session.task?.cancel(false)
        if (!online) {
            nextCheckAt = null
            pausedMs = delayMs
            return
        }
        pausedMs = null
        session.task = worker.schedule({ onMain(session) { onDue(session) } }, delayMs, TimeUnit.MILLISECONDS)
        nextCheckAt = SystemClock.elapsedRealtime() + delayMs
    }

    private fun onDue(session: Session) {
        // The internet may have gone just after this check became due.
        if (checking || pausedMs != null) return
        // Opening Be now would interrupt someone who is using this app.
        val inUse = onChange != null && SystemClock.elapsedRealtime() - lastTouchAt < IN_USE_MS
        if (inUse) schedule(session, POSTPONE_MS) else startCycle(session)
        onChange?.invoke()
    }

    private fun startCycle(session: Session, readTrip: Boolean = false) {
        checking = true
        readingTrip = readTrip
        nextCheckAt = null
        pausedMs = null
        hideOverlay()
        session.task?.cancel(false)
        session.task = worker.submit { if (readTrip) runReadTrip(session) else runCycle(session) }
        onChange?.invoke()
    }

    private fun end() {
        val session = session ?: return
        session.active = false
        session.task?.cancel(true)
        this.session = null
        checking = false
        readingTrip = false
        nextCheckAt = null
        pausedMs = null
        hideOverlay()
        wakeLocks.forEach { it.release() }
    }

    private fun runCycle(session: Session) {
        val result = try {
            check(session)
        } catch (_: InterruptedException) {
            return
        } catch (e: Throwable) {
            CycleResult(unexpectedError(e))
        }
        onMain(session) { finishCycle(session, result) }
    }

    private fun check(session: Session): CycleResult {
        // Android turns an interrupted request into an IOException, so Stop has to be checked before a retry.
        val telegram = Telegram(BuildConfig.TELEGRAM_TOKEN) { ms ->
            if (!session.active) throw InterruptedException()
            Thread.sleep(ms)
        }
        val conditions = settings.conditions
        val trip = settings.trip
        val cycle = WatchCycle(
            scan = scanner(session)::scan,
            send = { text ->
                if (!session.active) throw InterruptedException()
                telegram.sendMessage(BuildConfig.TELEGRAM_CHAT_ID, text)
            },
            trip = trip,
            state = settings,
            record = { date, cheapest ->
                PriceHistory.of(filesDir, trip)
                    .record(date, cheapest, System.currentTimeMillis(), conditions.longestGapMs)
            },
            notifyErrors = conditions.notifyErrors,
        )
        return cycle.run(conditions.dates, conditions.threshold, LocalDate.now(VIETNAM))
    }

    private fun finishCycle(session: Session, result: CycleResult) {
        checking = false
        lastCheckAt = SystemClock.elapsedRealtime()
        settings.addLog(result.log)
        val locked = isPhoneLocked()
        if (!locked) performGlobalAction(GLOBAL_ACTION_HOME)
        if (result.finished) settings.watching = false
        if (result.finished || !session.repeating) {
            end()
        } else {
            scheduleNext(session)
            // Over the lock screen the overlay would only get in the way of unlocking.
            if (!locked) showOverlay()
        }
        onChange?.invoke()
    }

    private fun runReadTrip(session: Session) {
        var error: String? = null
        val trip = try {
            scanner(session).readTrip()
        } catch (_: InterruptedException) {
            return
        } catch (e: ScanException) {
            error = e.message
            null
        } catch (e: Throwable) {
            error = unexpectedError(e)
            null
        }
        onMain(session) { finishReadTrip(session, trip, error) }
    }

    private fun finishReadTrip(session: Session, trip: Trip?, error: String?) {
        checking = false
        readingTrip = false
        tripError = error
        if (trip != null) settings.trip = trip
        settings.addLog(if (trip != null) "Đã lấy chặng từ Be: ${trip.describe()}" else "Không lấy được chặng từ Be: $error")
        openMainActivity()
        when {
            !session.repeating -> end()
            trip != null -> startCycle(session)
            // A check that is already due would hide the error at once.
            else -> scheduleNext(session, atLeastMs = POSTPONE_MS)
        }
        onChange?.invoke()
    }

    private fun scanner(session: Session) =
        FareScanner(AccessibilityBeDevice(this) { session.active }, settings.trip)

    /** Closes the conditions, which are saved by now. */
    private fun openMainActivity() = startActivity(
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )

    private fun onMain(session: Session, action: () -> Unit) = mainExecutor.execute {
        if (session.active) action()
    }

    private fun showOverlay() {
        if (overlay != null) return
        val view = View(this).apply {
            setBackgroundColor(Color.BLACK)
            contentDescription = getString(R.string.overlay_description)
            setOnClickListener {
                hideOverlay()
                // Returns to the screen that was left, which may hold unsaved conditions.
                startActivity(packageManager.getLaunchIntentForPackage(packageName))
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        getSystemService(WindowManager::class.java).addView(view, params)
        overlay = view
    }

    private fun hideOverlay() {
        overlay?.let { getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        overlay = null
    }

    /**
     * The screen lock covers scans and the time after the owner has tapped the overlay away;
     * the partial lock keeps the schedule running if the screen is switched off by hand.
     */
    @Suppress("DEPRECATION")
    private fun createWakeLocks() = listOf(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK to "sanvebe:screen",
        PowerManager.PARTIAL_WAKE_LOCK to "sanvebe:schedule",
    ).map { (level, tag) ->
        getSystemService(PowerManager::class.java).newWakeLock(level, tag).apply { setReferenceCounted(false) }
    }

    companion object {
        /** null while the accessibility service is off. */
        @SuppressLint("StaticFieldLeak") // Cleared in onUnbind and onDestroy.
        var instance: BeWatchService? = null
            private set

        private const val POSTPONE_MS = 60_000L
        private const val IN_USE_MS = 5 * 60_000L

        /** Set while a [ServiceScreen] is visible; called on the main thread when anything it shows may have changed. */
        var onChange: (() -> Unit)? = null

        /** When a [ServiceScreen] was last touched, in elapsedRealtime. */
        var lastTouchAt = 0L
    }
}
