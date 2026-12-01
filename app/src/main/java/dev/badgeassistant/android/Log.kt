package dev.badgeassistant.android

import android.util.Log

/** Everything logs under one tag so `adb logcat -s BadgeAssistant` shows the whole story. */
object L {
    const val TAG = "BadgeAssistant"
    fun i(msg: String) { Log.i(TAG, msg) }
    fun w(msg: String, t: Throwable? = null) { Log.w(TAG, msg, t) }
}
