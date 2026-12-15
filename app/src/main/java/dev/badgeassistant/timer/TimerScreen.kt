package dev.badgeassistant.timer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import dev.badgeassistant.badge.BadgeScreen
import java.io.ByteArrayOutputStream

object TimerColors {
    val GREEN = Color.rgb(60, 220, 140)
    val AMBER = Color.rgb(255, 184, 64)
    val RED = Color.rgb(255, 72, 72)
    val TRACK = Color.rgb(40, 40, 46)

    fun of(p: Phase) = when (p) {
        Phase.GREEN -> GREEN
        Phase.AMBER -> AMBER
        else -> RED
    }
}

/** "12:40", "+1:20". */
fun clockText(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** The speaker timer on the badge: a ring shrinking around the edge, the time large in the middle. */
class TimerScreen(private val timer: SpeakerTimer, private val now: () -> Long = System::currentTimeMillis) : BadgeScreen {
    override val refreshMs: Long = 1_000

    override fun frame(w: Int, h: Int, nowMs: Long): ByteArray {
        val v = timer.view(now())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val col = TimerColors.of(v.phase)
        val stroke = w * 0.05f
        val ring = RectF(stroke, stroke, w - stroke, h - stroke)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
        p.color = TimerColors.TRACK
        c.drawArc(ring, 0f, 360f, false, p)
        if (v.remainingMs > 0) {
            p.color = col
            c.drawArc(ring, -90f, 360f * v.fraction, false, p)
        } else {
            p.color = TimerColors.RED
            c.drawArc(ring, 0f, 360f, false, p)
        }
        val blinkOff = (nowMs / 500) % 2 == 1L
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        when (v.phase) {
            Phase.TIMES_UP -> if (!blinkOff) {
                t.color = TimerColors.RED; t.textSize = h * 0.15f
                c.drawText("Time's up", w / 2f, h * 0.50f, t)
            }
            Phase.OVERRUN -> {
                t.color = TimerColors.RED; t.textSize = h * 0.22f
                c.drawText("+" + clockText(v.overrunMs), w / 2f, h * 0.52f, t)
            }
            else -> if (!(v.paused && blinkOff)) {
                t.color = Color.WHITE; t.textSize = h * 0.24f
                c.drawText(clockText(v.remainingMs), w / 2f, h * 0.54f, t)
            }
        }
        if (v.paused) {
            t.color = Color.rgb(180, 180, 190); t.textSize = h * 0.06f; t.typeface = Typeface.DEFAULT
            c.drawText("Paused", w / 2f, h * 0.66f, t)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 60, out) // line art: small and quick to push
        bmp.recycle()
        return out.toByteArray()
    }
}
