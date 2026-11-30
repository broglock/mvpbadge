package dev.badgeassistant.badge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.Persona
import android.content.res.AssetManager
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Still avatar frames for the real badge, one per persona and state, drawn like the phone's
 * AvatarFace. Layout follows the badge's camera-preview screen (docs/zrun-protocol.md section 12):
 * round panel, and the badge draws a shutter button over the bottom centre, so the face sits
 * in the upper part of the frame.
 */
class AvatarFrames(private val assets: AssetManager? = null, private val quality: Int = 70) {
    private val cache = HashMap<Triple<Persona, AvatarState, Int>, ByteArray>()
    private val animation = HashMap<Pair<Persona, AvatarState>, List<ByteArray>>()

    /**
     * The animation frames for a persona and state: the rendered character art in
     * assets/avatar (tools/avatar/render_avatar.py), or one drawn placeholder frame if missing.
     * For IDLE, frame 0 is the resting face and frame 1 the blink.
     */
    @Synchronized
    fun frames(persona: Persona, state: AvatarState): List<ByteArray> = animation.getOrPut(persona to state) {
        val fromAssets = runCatching {
            val manifest = JSONObject(assets!!.open("avatar/avatar.json").bufferedReader().readText())
            val dir = persona.name.lowercase()
            val list = manifest.getJSONObject(dir).getJSONArray(state.name.lowercase())
            (0 until list.length()).map { i -> assets.open("avatar/$dir/${list.getString(i)}").readBytes() }
        }.getOrNull()
        fromAssets?.takeIf { it.isNotEmpty() } ?: listOf(jpeg(persona, state))
    }

    @Synchronized
    fun jpeg(persona: Persona, state: AvatarState, w: Int = 368, h: Int = 368): ByteArray =
        cache.getOrPut(Triple(persona, state, w * 10_000 + h)) { encode(draw(persona, state, w, h)) }

    private fun faceColor(p: Persona) = when (p) {
        Persona.LILI -> Color.rgb(0xE0, 0x7B, 0xB5)
        Persona.LEEROY -> Color.rgb(0x3F, 0xA7, 0xC9)
    }

    private fun draw(persona: Persona, state: AvatarState, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val dark = Color.rgb(0x15, 0x15, 0x1C)
        c.drawColor(dark)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = w / 2f
        val cy = h * 0.42f
        val r = w * 0.30f

        p.color = faceColor(persona)
        if (state == AvatarState.LISTENING) {
            p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.06f
            c.drawCircle(cx, cy, r * 1.18f, p)
            p.style = Paint.Style.FILL
        }
        c.drawCircle(cx, cy, r, p)

        p.color = dark
        val eyeY = cy - r * 0.25f
        val eyeDx = r * 0.36f
        val eyeW = r * 0.14f
        val eyeH = r * 0.22f
        for (x in listOf(cx - eyeDx, cx + eyeDx)) {
            c.drawRoundRect(RectF(x - eyeW / 2, eyeY - eyeH / 2, x + eyeW / 2, eyeY + eyeH / 2), eyeW / 2, eyeW / 2, p)
        }
        val mouthY = cy + r * 0.36f
        when (state) {
            AvatarState.TALKING -> {
                val mh = r * 0.30f
                c.drawRoundRect(RectF(cx - r * 0.25f, mouthY - mh / 2, cx + r * 0.25f, mouthY + mh / 2), mh / 2, mh / 2, p)
            }
            AvatarState.THINKING -> for (i in -1..1) c.drawCircle(cx + i * r * 0.22f, mouthY, r * 0.07f, p)
            else -> c.drawRoundRect(RectF(cx - r * 0.22f, mouthY - r * 0.035f, cx + r * 0.22f, mouthY + r * 0.035f), r * 0.035f, r * 0.035f, p)
        }
        return bmp
    }

    /** The same face as a PNG (the badge's AI-image feature sends PNGs). */
    fun png(persona: Persona, state: AvatarState, w: Int = 368, h: Int = 368): ByteArray =
        ByteArrayOutputStream().also { draw(persona, state, w, h).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun encode(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /** Ten numbered bands and an edge circle, for checking what part of a frame the badge shows. */
    fun calibration(w: Int = 368, h: Int = 368): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val colors = intArrayOf(
            Color.rgb(200, 30, 30), Color.rgb(230, 120, 20), Color.rgb(200, 200, 20), Color.rgb(40, 170, 40),
            Color.rgb(20, 150, 150), Color.rgb(30, 80, 200), Color.rgb(120, 40, 190), Color.rgb(200, 40, 150),
            Color.rgb(110, 110, 110), Color.rgb(240, 240, 240),
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = h / 13f }
        for (i in 0 until 10) {
            p.color = colors[i]
            c.drawRect(0f, h * i / 10f, w.toFloat(), h * (i + 1) / 10f, p)
            p.color = if (i == 9) Color.BLACK else Color.WHITE
            for (x in listOf(0.2f, 0.5f, 0.8f)) c.drawText("${i + 1}", w * x, h * (i + 0.8f) / 10f, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.YELLOW
        c.drawCircle(w / 2f, h / 2f, w / 2f - 2f, p)
        return encode(bmp)
    }
}
