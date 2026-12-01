package dev.badgeassistant.sounds

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.RealBadge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * The sound board: short original sounds (assets/sounds, made by tools/sounds/make_sounds.py).
 * On the badge speaker the badge's chat screen must be open (its A2DP only connects then,
 * docs/zrun-protocol.md 13.x), so while the board is open with [onBadge] set it holds the chat
 * screen open, keeps it alive and shows each sound's name there; the avatar pauses meanwhile.
 */
class SoundBoard(private val context: Context, private val badge: RealBadge, private val scope: CoroutineScope) {
    data class Sound(val id: String, val title: String, val group: String, val file: String)

    val sounds: List<Sound> = runCatching {
        val a = JSONArray(context.assets.open("sounds/sounds.json").bufferedReader().readText())
        (0 until a.length()).map { i ->
            a.getJSONObject(i).let { Sound(it.getString("id"), it.getString("title"), it.getString("group"), it.getString("file")) }
        }
    }.getOrDefault(emptyList())

    private val prefs = context.getSharedPreferences("sound_board", Context.MODE_PRIVATE)
    private val _onBadge = MutableStateFlow(prefs.getBoolean("on_badge", true))
    /** Play on the badge's speaker (true) or the phone's. */
    val onBadge: StateFlow<Boolean> = _onBadge
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    private var open = false
    private var keepAlive: Job? = null
    private var player: MediaPlayer? = null

    fun setOnBadge(on: Boolean) {
        _onBadge.value = on
        prefs.edit().putBoolean("on_badge", on).apply()
        if (open) scope.launch { if (on) holdBadge() else releaseBadge() }
    }

    /** The sound board screen was shown. */
    fun opened() {
        open = true
        if (_onBadge.value) scope.launch { holdBadge() }
    }

    /** The sound board screen was left. */
    fun closed() {
        open = false
        player?.release(); player = null
        scope.launch { releaseBadge() }
    }

    private suspend fun holdBadge() {
        if (!badge.ready.value) { _status.value = "Badge not connected: sounds play on the phone."; return }
        _status.value = "Connecting the badge speaker…"
        badge.beginSoundBoard()
        badge.chatStatus(7)
        badge.chatAnswer("Sound board")
        keepAlive?.cancel()
        keepAlive = scope.launch {
            while (isActive) {
                delay(KEEP_ALIVE_MS)
                if (!badge.ready.value) continue
                if (!badge.isChatOpen) badge.chatScreen(true)
                badge.chatStatus(7)
            }
        }
        val up = badge.awaitA2dp(A2DP_WAIT_MS)
        _status.value = if (up) "Badge speaker ready." else "Badge speaker not connected yet: sounds may play on the phone."
    }

    private suspend fun releaseBadge() {
        keepAlive?.cancel(); keepAlive = null
        badge.endSoundBoard()
        _status.value = ""
    }

    fun play(sound: Sound) {
        scope.launch {
            if (_onBadge.value && badge.ready.value) {
                if (!badge.soundBoard.value || !badge.isChatOpen) holdBadge()
                if (!badge.a2dp.value) badge.awaitA2dp(A2DP_WAIT_MS)
                badge.chatAnswer(sound.title)
            }
            player?.release()
            player = runCatching {
                context.assets.openFd("sounds/${sound.file}").use { fd ->
                    MediaPlayer().apply {
                        setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                        prepare()
                        start()
                    }
                }
            }.onFailure { L.w("sound board: ${sound.id} failed", it) }.getOrNull()
            L.i("sound board: ${sound.id} via ${badge.route(AudioAttributes.USAGE_MEDIA)}")
        }
    }

    private companion object {
        const val KEEP_ALIVE_MS = 4_000L
        const val A2DP_WAIT_MS = 4_500L
    }
}
