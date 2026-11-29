package dev.badgeassistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.Persona

private fun faceColor(p: Persona) = when (p) {
    Persona.LILI -> Color(0xFFE07BB5)
    Persona.LEEROY -> Color(0xFF3FA7C9)
}

/** Placeholder avatar: blinks when idle, pulses when listening, dots when thinking, mouth moves when talking. */
@Composable
fun AvatarFace(persona: Persona, state: AvatarState, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "face")
    val blink by t.animateFloat(
        1f, 1f,
        infiniteRepeatable(keyframes { durationMillis = 3200; 1f at 2900; 0.1f at 3000; 1f at 3100 }),
        label = "blink",
    )
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "pulse")
    val mouth by t.animateFloat(0.15f, 1f, infiniteRepeatable(tween(180), RepeatMode.Reverse), label = "mouth")
    val dots by t.animateFloat(0f, 3f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "dots")

    val color = faceColor(persona)
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        drawCircle(Color(0xFF15151C), r, c)
        if (state == AvatarState.LISTENING) {
            drawCircle(color.copy(alpha = 1f - pulse), r * (0.8f + 0.18f * pulse), c, style = Stroke(r * 0.04f))
        }
        drawCircle(color, r * 0.72f, c)

        val eyeY = c.y - r * 0.18f
        val eyeDx = r * 0.26f
        val eyeH = r * 0.16f * (if (state == AvatarState.IDLE) blink else 1f)
        val eyeW = r * 0.10f
        for (x in listOf(c.x - eyeDx, c.x + eyeDx)) {
            drawRoundRect(
                Color(0xFF15151C), Offset(x - eyeW / 2, eyeY - eyeH / 2), Size(eyeW, eyeH), CornerRadius(eyeW / 2),
            )
        }

        val mouthY = c.y + r * 0.26f
        when (state) {
            AvatarState.TALKING -> {
                val h = r * 0.22f * mouth
                drawRoundRect(
                    Color(0xFF15151C), Offset(c.x - r * 0.18f, mouthY - h / 2), Size(r * 0.36f, h), CornerRadius(h / 2),
                )
            }
            AvatarState.THINKING -> {
                val active = dots.toInt()
                for (i in 0..2) {
                    val a = if (i == active) 1f else 0.35f
                    drawCircle(Color(0xFF15151C).copy(alpha = a), r * 0.05f, Offset(c.x + (i - 1) * r * 0.16f, mouthY))
                }
            }
            else -> drawRoundRect(
                Color(0xFF15151C), Offset(c.x - r * 0.16f, mouthY - r * 0.025f), Size(r * 0.32f, r * 0.05f), CornerRadius(r * 0.025f),
            )
        }
    }
}
