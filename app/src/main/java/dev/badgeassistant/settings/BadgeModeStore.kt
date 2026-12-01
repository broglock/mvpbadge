package dev.badgeassistant.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * How a conversation uses the real badge. The badge firmware only connects its speaker while its
 * own chat screen shows, and drops it for any picture we send (docs/zrun-protocol.md 13.3, 13.4),
 * so the avatar and the badge's speaker/mic cannot be used together.
 */
enum class BadgeMode {
    /** The badge listens and talks itself and shows its chat screen during conversations. */
    BADGE_VOICE,

    /** Our avatar stays on the badge all the time; the phone listens and talks. */
    AVATAR,
}

class BadgeModeStore(context: Context) {
    private val prefs = context.getSharedPreferences("badge_mode", Context.MODE_PRIVATE)
    private val _mode = MutableStateFlow(
        runCatching { BadgeMode.valueOf(prefs.getString(KEY, null) ?: "") }.getOrDefault(BadgeMode.BADGE_VOICE),
    )
    val mode: StateFlow<BadgeMode> = _mode

    fun set(mode: BadgeMode) {
        prefs.edit().putString(KEY, mode.name).apply()
        _mode.value = mode
    }

    private companion object {
        const val KEY = "mode"
    }
}
