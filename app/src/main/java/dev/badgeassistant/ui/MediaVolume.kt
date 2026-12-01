package dev.badgeassistant.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** Maps between a slider position (0..1) and Android's whole volume steps (0..max). */
object VolumeSteps {
    fun toFraction(index: Int, max: Int): Float = if (max <= 0) 0f else index.coerceIn(0, max).toFloat() / max
    fun toIndex(fraction: Float, max: Int): Int = if (max <= 0) 0 else (fraction.coerceIn(0f, 1f) * max).roundToInt()
    fun percent(index: Int, max: Int): Int = (toFraction(index, max) * 100).roundToInt()
}

private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

/** Where media audio goes right now, in words: "badge speaker (E87)", "phone speaker", ... */
private fun mediaOutput(audio: AudioManager): String {
    if (Build.VERSION.SDK_INT < 33) return "current output"
    val dev = audio.getAudioDevicesForAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(),
    ).firstOrNull() ?: return "current output"
    return when (dev.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "phone speaker"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth: ${dev.productName}"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "headphones"
        else -> dev.productName.toString().ifBlank { "current output" }
    }
}

/**
 * Slider for the phone's media volume. The app plays speech and sounds as media, so while the
 * badge speaker is connected (badge chat screen open) this sets the badge's loudness. Android keeps
 * a separate level per output device, so the slider also says which device it is setting, and
 * follows the phone's volume buttons and output changes.
 */
@Composable
fun MediaVolumeSlider(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var index by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var output by remember { mutableStateOf(mediaOutput(audio)) }

    DisposableEffect(audio) {
        fun refresh() {
            index = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            output = mediaOutput(audio)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = refresh()
        }
        val filter = IntentFilter(VOLUME_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
        val devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
        }
        audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        onDispose {
            context.unregisterReceiver(receiver)
            audio.unregisterAudioDeviceCallback(devices)
        }
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Volume", Modifier.weight(1f))
            Text("${VolumeSteps.percent(index, max)}%")
        }
        Slider(
            value = VolumeSteps.toFraction(index, max),
            onValueChange = { f ->
                val want = VolumeSteps.toIndex(f, max)
                if (want != index) {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
                    index = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
            },
            steps = (max - 1).coerceAtLeast(0),
        )
        Text("Setting: $output", style = MaterialTheme.typography.bodySmall)
    }
}
