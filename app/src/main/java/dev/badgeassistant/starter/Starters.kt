package dev.badgeassistant.starter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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

/**
 * Draws a starter line over an avatar frame: a dark band across the lower part of the circle, above
 * the badge's own shutter button, with large white text on one or two lines, shrunk to fit.
 */
object CaptionPainter {
    fun paint(avatarJpeg: ByteArray, text: String): ByteArray {
        val src = BitmapFactory.decodeByteArray(avatarJpeg, 0, avatarJpeg.size) ?: return avatarJpeg
        val bmp = src.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== src) src.recycle() }
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        val c = Canvas(bmp)
        val top = h * 0.66f; val bottom = h * 0.86f
        c.drawRect(0f, top, w, bottom, Paint().apply { color = Color.argb(215, 0, 0, 0) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        val maxWidth = w * 0.66f
        var size = h * 0.075f
        var rows: List<String>
        while (true) {
            p.textSize = size
            rows = wrap(text, p, maxWidth)
            if ((rows.size <= 2 && rows.all { p.measureText(it) <= maxWidth }) || size < h * 0.04f) break
            size *= 0.92f
        }
        rows = rows.take(2)
        val lineH = p.textSize * 1.15f
        val firstBaseline = (top + bottom) / 2f - (rows.size - 1) * lineH / 2f + p.textSize * 0.35f
        rows.forEachIndexed { i, row -> c.drawText(row, w / 2f, firstBaseline + i * lineH, p) }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out) // like the radar: keeps pushes near 1 s
        bmp.recycle()
        return out.toByteArray()
    }

    private fun wrap(text: String, p: Paint, maxWidth: Float): List<String> {
        val rows = mutableListOf<String>()
        var row = ""
        for (word in text.split(' ').filter { it.isNotBlank() }) {
            val tryRow = if (row.isEmpty()) word else "$row $word"
            if (p.measureText(tryRow) <= maxWidth || row.isEmpty()) row = tryRow else { rows += row; row = word }
        }
        if (row.isNotEmpty()) rows += row
        return rows
    }
}
