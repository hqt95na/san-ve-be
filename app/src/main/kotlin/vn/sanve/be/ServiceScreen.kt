package vn.sanve.be

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import android.widget.Toast

/** A screen that follows the service, and holds back scheduled checks while it is being used. */
abstract class ServiceScreen : Activity() {
    private val onChange = { render() }

    protected abstract fun render()

    override fun onStart() {
        super.onStart()
        BeWatchService.onChange = onChange
        render()
    }

    override fun onStop() {
        // The next screen starts before this one stops, and may have taken over already.
        if (BeWatchService.onChange === onChange) BeWatchService.onChange = null
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        BeWatchService.lastTouchAt = SystemClock.elapsedRealtime()
    }

    /** Why Be cannot be checked on this phone, or null. */
    protected fun checkingProblem(): String? = when {
        BuildConfig.TELEGRAM_TOKEN.isEmpty() || BuildConfig.TELEGRAM_CHAT_ID.isEmpty() -> getString(R.string.error_telegram_missing)
        BeWatchService.instance == null -> getString(R.string.error_service_off)
        BeWatchService.instance?.online == false -> getString(R.string.error_offline)
        else -> null
    }

    protected fun openAccessibilitySettings() =
        startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))

    protected fun onClick(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { action() }

    protected fun setText(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    protected fun show(id: Int, visible: Boolean) = findViewById<View>(id).visibleIf(visible)

    protected fun View.visibleIf(visible: Boolean) {
        visibility = if (visible) View.VISIBLE else View.GONE
    }

    protected fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
