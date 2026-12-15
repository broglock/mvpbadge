package dev.badgeassistant.settings

import android.content.Context
import dev.badgeassistant.core.WakeSensitivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** "Wake word sensitivity" (Settings). Medium by default. */
class WakeSensitivityStore(context: Context) {
    private val prefs = context.getSharedPreferences("wake", Context.MODE_PRIVATE)
    private val _level = MutableStateFlow(
        prefs.getString(KEY, null)?.let { runCatching { WakeSensitivity.valueOf(it) }.getOrNull() } ?: WakeSensitivity.MEDIUM,
    )
    val level: StateFlow<WakeSensitivity> = _level

    fun set(s: WakeSensitivity) {
        prefs.edit().putString(KEY, s.name).apply()
        _level.value = s
    }

    private companion object {
        const val KEY = "sensitivity"
    }
}
