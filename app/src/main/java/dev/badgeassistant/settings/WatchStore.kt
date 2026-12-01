package dev.badgeassistant.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether proactive tracker scanning runs in the background, and how often (minutes between scans). */
class WatchStore(context: Context) {
    private val prefs = context.getSharedPreferences("tracker_watch", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(ON, false))
    val enabled: StateFlow<Boolean> = _enabled
    private val _minutes = MutableStateFlow(prefs.getInt(MINS, DEFAULT_MIN).takeIf { it in CHOICES } ?: DEFAULT_MIN)
    val minutes: StateFlow<Int> = _minutes

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(ON, on).apply()
        _enabled.value = on
    }

    fun setMinutes(m: Int) {
        prefs.edit().putInt(MINS, m).apply()
        _minutes.value = m
    }

    fun intervalMs(): Long = _minutes.value * 60_000L

    companion object {
        val CHOICES = listOf(5, 15, 30)
        const val DEFAULT_MIN = 15
        private const val ON = "enabled"
        private const val MINS = "minutes"
    }
}
