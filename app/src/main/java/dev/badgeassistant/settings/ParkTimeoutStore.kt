package dev.badgeassistant.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Minutes the badge stays on its own video after a side press before the avatar returns (0 = never). */
class ParkTimeoutStore(context: Context) {
    private val prefs = context.getSharedPreferences("park_timeout", Context.MODE_PRIVATE)
    private val _minutes = MutableStateFlow(prefs.getInt(KEY, DEFAULT).takeIf { it in CHOICES } ?: DEFAULT)
    val minutes: StateFlow<Int> = _minutes

    fun set(minutes: Int) {
        prefs.edit().putInt(KEY, minutes).apply()
        _minutes.value = minutes
    }

    companion object {
        val CHOICES = listOf(0, 1, 2, 5, 10)
        const val DEFAULT = 2
        private const val KEY = "minutes"
    }
}
