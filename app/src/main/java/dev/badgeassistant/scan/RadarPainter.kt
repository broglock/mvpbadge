package dev.badgeassistant.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the tracker radar: rings, a turning sweep with a fading trail, and one blip per device
 * (angle fixed per address, distance from signal strength). Blips glow as the sweep passes.
 * Colours: trackers amber, trackers heard for 10+ minutes red (provisional), everything else cyan
 * (including Find My devices near their owner).
 * Used for the phone screen (through Compose's native canvas) and for the badge's frames.
 */
object RadarPainter {
    val BG = Color.rgb(4, 16, 22)
    val GRID = Color.rgb(22, 82, 74)
    val SWEEP = Color.rgb(60, 255, 190)
    val DEVICE = Color.rgb(90, 200, 255)
    val TRACKER = Color.rgb(255, 184, 64)
    val LINGER = Color.rgb(255, 72, 72)

    // by severity
    val HIGH = Color.rgb(255, 72, 72)
    val MEDIUM = Color.rgb(255, 184, 64)
    val LOW = Color.rgb(120, 170, 220)
    val INFO = Color.rgb(90, 200, 255)

    fun color(sev: Severity) = when (sev) {
        Severity.HIGH -> HIGH
        Severity.MEDIUM -> MEDIUM
        Severity.LOW -> LOW
        Severity.INFO -> INFO
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun colorFor(s: Sighting) = color(Risk.assess(s).severity)

    /**
     * @param sweepDeg sweep position, 0 = up, clockwise.
     * @param nowMs used to fade devices not heard for a while.
     */
    /** One dot on the radar: [key] fixes its bearing, [rssi] its distance. */
    data class Blip(val key: String, val rssi: Int, val severity: Severity, val lastSeenMs: Long)

    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, sweepDeg: Float, sightings: List<Sighting>, nowMs: Long, fill: Boolean = true) =
        drawBlips(c, cx, cy, r, sweepDeg, sightings.map { Blip(it.address, it.rssiLast, Risk.assess(it).severity, it.lastSeenMs) }, nowMs, fill)

    fun drawBlips(c: Canvas, cx: Float, cy: Float, r: Float, sweepDeg: Float, blips: List<Blip>, nowMs: Long, fill: Boolean = true) {
        if (fill) {
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(cx, cy, r, Color.rgb(8, 40, 44), BG, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, p)
            p.shader = null
        }
        // rings and cross hairs
        p.style = Paint.Style.STROKE
        p.color = GRID
        p.strokeWidth = r * 0.012f
        for (k in 1..4) c.drawCircle(cx, cy, r * k / 4f, p)
        c.drawLine(cx - r, cy, cx + r, cy, p)
        c.drawLine(cx, cy - r, cx, cy + r, p)
        // sweep trail: a 70-degree wedge fading behind the beam
        p.style = Paint.Style.FILL
        val start = sweepDeg - 90f // canvas 0 deg is 3 o'clock
        val trail = SweepGradient(
            cx, cy,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, withAlpha(SWEEP, 110)),
            floatArrayOf(0f, 1f - 70f / 360f, 1f),
        )
        val m = android.graphics.Matrix().apply { setRotate(start, cx, cy) }
        trail.setLocalMatrix(m)
        p.shader = trail
        c.drawCircle(cx, cy, r, p)
        p.shader = null
        // beam
        p.style = Paint.Style.STROKE
        p.color = SWEEP
        p.strokeWidth = r * 0.018f
        val a = Math.toRadians(sweepDeg.toDouble())
        c.drawLine(cx, cy, cx + r * sin(a).toFloat(), cy - r * cos(a).toFloat(), p)
        // blips
        p.style = Paint.Style.FILL
        for (s in blips) {
            val ang = RadarPlot.angle(s.key)
            val d = RadarPlot.distance(s.rssi) * r * 0.96f
            val ar = Math.toRadians(ang.toDouble())
            val x = cx + d * sin(ar).toFloat()
            val y = cy - d * cos(ar).toFloat()
            // brightest right after the beam passes, dimmer as it moves on
            val behind = ((sweepDeg - ang) % 360f + 360f) % 360f
            val glow = 1f - (behind / 360f) * 0.7f
            val stale = ((nowMs - s.lastSeenMs) / 30_000f).coerceIn(0f, 0.7f) // fades if not heard for a while
            val alpha = (255 * glow * (1f - stale)).toInt().coerceIn(40, 255)
            val sev = s.severity
            val col = color(sev)
            val size = r * if (sev == Severity.HIGH || sev == Severity.MEDIUM) 0.05f else 0.032f
            p.color = withAlpha(col, alpha / 3)
            c.drawCircle(x, y, size * 2.2f, p)
            p.color = withAlpha(col, alpha)
            c.drawCircle(x, y, size, p)
        }
        // centre: the wearer
        p.color = SWEEP
        c.drawCircle(cx, cy, r * 0.03f, p)
    }

    /**
     * A 368x368 frame for the badge's round screen. The badge draws its shutter button over the
     * bottom centre, so the radar sits high and the counts go just above that button.
     */
    fun badgeFrame(w: Int, h: Int, sweepDeg: Float, sightings: List<Sighting>, nowMs: Long): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(BG)
        val r = w * 0.31f
        draw(c, w / 2f, h * 0.40f, r, sweepDeg, sightings, nowMs)
        val high = sightings.count { Risk.assess(it).severity == Severity.HIGH }
        val medium = sightings.count { Risk.assess(it).severity == Severity.MEDIUM }
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = w * 0.058f
        }
        val line = when {
            high > 0 -> "$high high-risk nearby"
            medium > 0 -> "$medium to check nearby"
            else -> "Nothing risky"
        }
        t.color = if (high > 0) HIGH else if (medium > 0) MEDIUM else SWEEP
        c.drawText(line, w / 2f, h * 0.785f, t)
        t.textSize = w * 0.042f
        t.typeface = Typeface.DEFAULT
        t.color = Color.rgb(150, 190, 200)
        c.drawText("${sightings.size} devices", w / 2f, h * 0.835f, t)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** The Wi-Fi radar frame: same layout, dots are access points, counts are networks. */
    fun wifiFrame(w: Int, h: Int, sweepDeg: Float, nets: List<dev.badgeassistant.wifi.WifiNet>, nowMs: Long): ByteArray {
        val findings = dev.badgeassistant.wifi.WifiRisk.assess(nets).associateBy { it.net.bssid }
        val blips = nets.map { n -> Blip(n.bssid, n.rssi, findings[n.bssid]?.severity ?: Severity.LOW, nowMs) }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(BG)
        drawBlips(c, w / 2f, h * 0.40f, w * 0.31f, sweepDeg, blips, nowMs)
        val high = blips.count { it.severity == Severity.HIGH }
        val medium = blips.count { it.severity == Severity.MEDIUM }
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; textSize = w * 0.058f
        }
        t.color = if (high > 0) HIGH else if (medium > 0) MEDIUM else SWEEP
        c.drawText(when { high > 0 -> "$high high-risk Wi-Fi"; medium > 0 -> "$medium Wi-Fi to check"; else -> "Scanning Wi-Fi" }, w / 2f, h * 0.785f, t)
        t.textSize = w * 0.042f; t.typeface = Typeface.DEFAULT; t.color = Color.rgb(150, 190, 200)
        c.drawText("${nets.size} networks", w / 2f, h * 0.835f, t)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
