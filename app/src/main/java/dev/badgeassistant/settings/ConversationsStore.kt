package dev.badgeassistant.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** "Conversations and recordings": meet mode, talk recordings and memory in prompts. Off by default. */
class ConversationsStore(context: Context) {
    private val prefs = context.getSharedPreferences("conversations", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, false))
    val enabled: StateFlow<Boolean> = _enabled

    fun set(on: Boolean) {
        prefs.edit().putBoolean(KEY, on).apply()
        _enabled.value = on
    }

    private companion object {
        const val KEY = "enabled"
    }
}
