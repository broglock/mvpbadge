package dev.badgeassistant.badge

import android.content.Context
import dev.badgeassistant.android.L
import dev.badgeassistant.content.ContentStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * The looping clips the badge plays on its own whenever nothing else is on screen (its wallpaper,
 * docs/zrun-protocol.md section 16). The badge holds one at a time; the app carries them all
 * (assets/clips, rendered by tools/avatar/render_defender.py, render_mvp_cog.py and
 * render_turntable.py) and swaps. Clips fetched by [ContentStore] win over the packaged ones.
 */
class BadgeVideos(
    private val context: Context,
    private val badge: RealBadge,
    private val scope: CoroutineScope,
    private val content: ContentStore,
) {
    data class Clip(val id: String, val title: String, val file: String)

    sealed interface Status {
        data object Idle : Status
        data class Uploading(val clip: Clip) : Status
        data class Done(val clip: Clip) : Status
        data class Failed(val clip: Clip, val reason: String) : Status
    }

    private val _clips = MutableStateFlow(readClips())
    /** The clips on offer; grows when [reload] runs after a content update. */
    val clips: StateFlow<List<Clip>> = _clips

    private fun readClips(): List<Clip> = runCatching {
        val a = JSONArray(content.text("clips/clips.json"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Clip(it.getString("id"), it.getString("title"), it.getString("file")) } }
    }.getOrDefault(emptyList())

    /** Re-reads the clip list after new content has been fetched. */
    fun reload() { _clips.value = readClips() }

    private val prefs = context.getSharedPreferences("badge_video", Context.MODE_PRIVATE)
    private val _current = MutableStateFlow(prefs.getString("current", null))
    /** Id of the clip last put on the badge by the app. */
    val current: StateFlow<String?> = _current
    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    /** After each connect: if the chosen clip is gone (the badge menu's trash wipes it), put it back. */
    suspend fun restoreIfMissing() {
        val id = _current.value ?: return
        if (_status.value is Status.Uploading) return
        if (!needsRestore(id, badge.mediaNames())) return
        L.i("badge video $id: missing from the badge, putting it back")
        choose(id)
    }

    fun choose(id: String) {
        val clip = _clips.value.firstOrNull { it.id == id } ?: return
        if (_status.value is Status.Uploading) return
        _status.value = Status.Uploading(clip)
        scope.launch {
            val fileName = "v_${clip.id}.avi"
            val result = when {
                !badge.ready.value -> Status.Failed(clip, "badge not connected")
                // Already there (chosen before, or put there another way): no 30-50 s re-upload.
                badge.mediaNames()?.contains(fileName) == true -> {
                    L.i("badge video ${clip.id}: already on the badge, not uploading")
                    Status.Done(clip)
                }
                else -> {
                    val data = content.bytes("clips/${clip.file}")
                    val replaced = badge.replaceWallpaper(data, fileName)
                    if (replaced != null) Status.Done(clip) else Status.Failed(clip, "upload failed")
                }
            }
            if (result is Status.Done) {
                prefs.edit().putString("current", clip.id).apply()
                _current.value = clip.id
            }
            L.i("badge video ${clip.id}: $result")
            _status.value = result
        }
    }

    companion object {
        /** True only when a clip was chosen and a successful listing shows it isn't there. */
        fun needsRestore(current: String?, names: List<String>?): Boolean =
            current != null && names != null && "v_$current.avi" !in names
    }
}
