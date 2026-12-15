package dev.badgeassistant.starter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.ByteArrayOutputStream

/** Settings → Conversation starters: on/off (off by default) and the owner's lines. */
class StarterStore(context: Context) {
    private val prefs = context.getSharedPreferences("starters", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", false))
    val enabled: StateFlow<Boolean> = _enabled
    private val _lines = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("lines", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList()),
    )
    val lines: StateFlow<List<String>> = _lines

    fun setEnabled(on: Boolean) { prefs.edit().putBoolean("enabled", on).apply(); _enabled.value = on }
    fun setLines(l: List<String>) { prefs.edit().putString("lines", JSONArray(l).toString()).apply(); _lines.value = l }
}

/** Which starter line shows now: each for [periodMs], in order, blank lines skipped. */
object StarterRotation {
    const val PERIOD_MS = 30_000L

    fun current(lines: List<String>, nowMs: Long, periodMs: Long = PERIOD_MS): String? {
        val shown = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (shown.isEmpty()) return null
        return shown[((nowMs / periodMs) % shown.size).toInt()]
    }
}

/** Where a curved starter line goes: on an arc over the top and down the sides, clear of the badge's button. */
data class CaptionArc(
    val textSize: Float, val radius: Float, val startDeg: Float, val sweepDeg: Float,
    val textWidth: Float, val arcLength: Float,
) {
    companion object {
        /** From about 8 o'clock, over the top, to about 4 o'clock (canvas degrees: 0 = 3 o'clock, clockwise). */
        const val START_DEG = 150f
        const val SWEEP_DEG = 240f

        /** Largest text that fits the arc; glyphs grow outward from the path, so the path sits a text height in. */
        fun layout(w: Int, h: Int, text: String, measure: (size: Float, text: String) -> Float): CaptionArc {
            val edge = minOf(w, h) / 2f * (176f / 184f) // the visible circle, a little inside the picture
            var size = h * 0.075f
            while (true) {
                val radius = edge - size - 2f
                val arc = (2 * Math.PI * radius * SWEEP_DEG / 360f).toFloat()
                val width = measure(size, text)
                if (width <= arc * 0.92f || size <= h * 0.035f) return CaptionArc(size, radius, START_DEG, SWEEP_DEG, width, arc)
                size *= 0.92f
            }
        }
    }
}

/**
 * Draws a starter line over an avatar frame, curved around the top and sides of the circle on a dark band
 * (owner, 2026-12-02: the badge's own white button covers the bottom of the screen).
 */
object CaptionPainter {
    fun paint(avatarJpeg: ByteArray, text: String): ByteArray {
        val src = BitmapFactory.decodeByteArray(avatarJpeg, 0, avatarJpeg.size) ?: return avatarJpeg
        val bmp = src.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== src) src.recycle() }
        val w = bmp.width; val h = bmp.height
        val cx = w / 2f; val cy = h / 2f
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
        val a = CaptionArc.layout(w, h, text) { size, t -> p.textSize = size; p.measureText(t) }
        p.textSize = a.textSize
        // A dark band just behind the words, centred on 12 o'clock.
        val textSweep = Math.toDegrees((a.textWidth / a.radius).toDouble()).toFloat() + 8f
        val bandR = a.radius + a.textSize * 0.36f
        val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = a.textSize * 1.45f; strokeCap = Paint.Cap.ROUND; color = Color.argb(190, 0, 0, 0)
        }
        c.drawArc(RectF(cx - bandR, cy - bandR, cx + bandR, cy + bandR), 270f - textSweep / 2f, textSweep, false, band)
        val path = Path().apply { addArc(RectF(cx - a.radius, cy - a.radius, cx + a.radius, cy + a.radius), a.startDeg, a.sweepDeg) }
        c.drawTextOnPath(text, path, (a.arcLength - a.textWidth) / 2f, 0f, p)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out) // like the radar: keeps pushes near 1 s
        bmp.recycle()
        return out.toByteArray()
    }
}
