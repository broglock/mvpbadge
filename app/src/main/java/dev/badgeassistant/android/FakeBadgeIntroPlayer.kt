package dev.badgeassistant.android

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.badgeassistant.core.IntroPlayer
import dev.badgeassistant.core.Persona
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Plays the intro video with sound on the phone's stand-in badge. [current] is non-null while playing. */
class FakeBadgeIntroPlayer(private val context: Context) : IntroPlayer {
    private val _current = MutableStateFlow<ExoPlayer?>(null)
    val current: StateFlow<ExoPlayer?> = _current.asStateFlow()

    override suspend fun play(persona: Persona) = withContext(Dispatchers.Main) {
        val player = ExoPlayer.Builder(context).build()
        _current.value = player
        try {
            suspendCancellableCoroutine { cont ->
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && cont.isActive) cont.resume(Unit)
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        L.w("intro failed: ${error.errorCodeName}", error)
                        if (cont.isActive) cont.resume(Unit)
                    }
                })
                player.setMediaItem(MediaItem.fromUri("asset:///whoami/whoami_intro.mp4"))
                player.prepare()
                player.play()
                cont.invokeOnCancellation { player.stop() }
            }
        } finally {
            _current.value = null
            player.release()
        }
    }
}
