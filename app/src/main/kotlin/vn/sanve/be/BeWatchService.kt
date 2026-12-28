package vn.sanve.be

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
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

/** Everything except [runCycle] and [check] runs on the main thread. */
class BeWatchService : AccessibilityService() {

    private class Session(val repeating: Boolean) {
        @Volatile var active = true
        var task: Future<*>? = null
    }

    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val settings by lazy { Settings(this) }
    private val history by lazy { PriceHistory(filesDir) }
    private val wakeLocks by lazy { createWakeLocks() }
    private var session: Session? = null
    private var overlay: View? = null
    private var lastCheckAt = 0L

    var checking = false
        private set

    /** In elapsedRealtime, or null when no check is waiting. */
    var nextCheckAt: Long? = null
        private set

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

    @SuppressLint("WakelockTimeout") // Held for as long as the owner keeps watching; end() releases it.
    private fun begin(repeating: Boolean) {
        end()
        val session = Session(repeating)
        this.session = session
        wakeLocks.forEach { it.acquire() }
        startCycle(session)
    }

    /** Applies a new interval to the check that is already waiting. */
    fun conditionsChanged() {
        val session = session ?: return
        if (!checking) scheduleNext(session)
        onChange?.invoke()
    }

    private fun scheduleNext(session: Session) =
        schedule(session, settings.conditions.delayMs(SystemClock.elapsedRealtime() - lastCheckAt))

    private fun schedule(session: Session, delayMs: Long) {
        session.task?.cancel(false)
        session.task = worker.schedule({ onMain(session) { onDue(session) } }, delayMs, TimeUnit.MILLISECONDS)
        nextCheckAt = SystemClock.elapsedRealtime() + delayMs
    }

    private fun onDue(session: Session) {
        if (checking) return
        // Opening Be now would interrupt someone who is using this app.
        val inUse = onChange != null && SystemClock.elapsedRealtime() - lastTouchAt < IN_USE_MS
        if (inUse) schedule(session, POSTPONE_MS) else startCycle(session)
        onChange?.invoke()
    }

    private fun startCycle(session: Session) {
        checking = true
        nextCheckAt = null
        hideOverlay()
        session.task?.cancel(false)
        session.task = worker.submit { runCycle(session) }
        onChange?.invoke()
    }

    private fun end() {
        val session = session ?: return
        session.active = false
        session.task?.cancel(true)
        this.session = null
        checking = false
        nextCheckAt = null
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
        val cycle = WatchCycle(
            scan = FareScanner(AccessibilityBeDevice(this) { session.active })::scan,
            send = { text ->
                if (!session.active) throw InterruptedException()
                telegram.sendMessage(BuildConfig.TELEGRAM_CHAT_ID, text)
            },
            state = settings,
            record = { date, cheapest ->
                history.record(date, cheapest, System.currentTimeMillis(), conditions.longestGapMs)
            },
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
                startActivity(
                    Intent(this@BeWatchService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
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
