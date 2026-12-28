package vn.sanve.be

import android.app.Activity
import android.os.SystemClock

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
}
