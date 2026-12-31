package com.dqggg.autocheckinassistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Privacy-minimal foreground detector for the official Leapmotor app.
 *
 * This first integration stage deliberately does not inspect the view tree,
 * read screen text, perform gestures, click controls, or interact with vehicle
 * functions. It only records that the target package became foreground-visible.
 */
class ZeroRunAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (packageName != TARGET_PACKAGE) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putLong(KEY_LAST_SEEN, System.currentTimeMillis())
            .putBoolean(KEY_EVER_SEEN, true)
            .apply()
    }

    override fun onInterrupt() = Unit

    companion object {
        const val TARGET_PACKAGE = "com.dahua.leapmotor"
        const val PREFERENCES = "zero_run_accessibility"
        const val KEY_LAST_SEEN = "last_foreground_seen_at"
        const val KEY_EVER_SEEN = "target_app_seen"
    }
}
