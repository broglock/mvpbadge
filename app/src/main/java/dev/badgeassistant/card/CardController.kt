package dev.badgeassistant.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.BadgeScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/** Settings → My card. Not secret (it's meant to be shared), so plain preferences. */
class CardStore(context: Context) {
    private val prefs = context.getSharedPreferences("card", Context.MODE_PRIVATE)
    private val _card = MutableStateFlow(
        Card(
            prefs.getString("name", "")!!, prefs.getString("title", "")!!, prefs.getString("company", "")!!,
            prefs.getString("email", "")!!, prefs.getString("linkedIn", "")!!,
        ),
    )
    val card: StateFlow<Card> = _card

    fun set(c: Card) {
        prefs.edit().putString("name", c.name).putString("title", c.title).putString("company", c.company)
            .putString("email", c.email).putString("linkedIn", c.linkedIn).apply()
        _card.value = c
    }
}

/** Draws a QR code with a label under it for the round badge screen (and the Settings preview). */
object QrPainter {
    fun bitmap(text: String, label: String, w: Int, h: Int): Bitmap {
        val m = QrMatrix.encode(text)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val target = (minOf(w, h) * 0.68f).toInt() // ~250 px on the 368 px badge picture: fits inside the circle
        val scale = maxOf(1, target / m.width)
        val size = m.width * scale
        val left = (w - size) / 2f
        val top = h * 0.44f - size / 2f
        val white = Paint().apply { color = Color.WHITE }
        val black = Paint().apply { color = Color.BLACK }
        c.drawRect(left, top, left + size, top + size, white)
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (m.get(x, y)) c.drawRect(left + x * scale, top + y * scale, left + (x + 1) * scale, top + (y + 1) * scale, black)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = h * 0.07f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText(label, w / 2f, top + size + h * 0.11f, text)
        return bmp
    }

    fun jpeg(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}

/** The QR card on the badge; the picture never changes, so it's drawn once. */
class QrScreen(private val text: String, private val label: String) : BadgeScreen {
    override val refreshMs: Long = 5_000
    private var cached: Pair<Int, ByteArray>? = null
    override fun frame(w: Int, h: Int, nowMs: Long): ByteArray =
        cached?.takeIf { it.first == w * 10_000 + h }?.second
            ?: QrPainter.jpeg(QrPainter.bitmap(text, label, w, h)).also { cached = (w * 10_000 + h) to it }
}

/** Shows the card or LinkedIn code on the badge for [SHOW_MS] or until hidden. */
class CardController(private val store: CardStore, private val scope: CoroutineScope) {
    enum class Which { CARD, LINKEDIN }

    private val _showing = MutableStateFlow<QrScreen?>(null)
    val showing: StateFlow<QrScreen?> = _showing
    private var timeout: Job? = null

    /** Puts the code up and returns the line to speak: "Scan away!", or what's missing in Settings. */
    fun show(which: Which): String {
        val card = store.card.value
        val screen = when (which) {
            Which.LINKEDIN -> CardContent.linkedInUrl(card.linkedIn)?.let { QrScreen(it, "LinkedIn") }
                ?: return "Add your LinkedIn link in Settings first."
            Which.CARD -> CardContent.vcard(card)?.let { QrScreen(it, "Scan to connect") }
                ?: return "Add your details under My card in Settings first."
        }
        L.i("card: showing ${which.name.lowercase()}")
        _showing.value = screen
        timeout?.cancel()
        timeout = scope.launch {
            delay(SHOW_MS)
            if (_showing.value === screen) hide()
        }
        return "Scan away!"
    }

    fun hide() {
        if (_showing.value != null) L.i("card: hidden")
        timeout?.cancel()
        _showing.value = null
    }

    companion object {
        const val SHOW_MS = 60_000L
    }
}
