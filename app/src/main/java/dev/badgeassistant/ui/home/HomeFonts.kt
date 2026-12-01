package dev.badgeassistant.ui.home

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import dev.badgeassistant.R

/** Typefaces for the main-page styles (SIL Open Font License, from github.com/google/fonts). */
object HomeFonts {
    val barlowCondensed = FontFamily(
        Font(R.font.barlow_condensed_medium, FontWeight.Medium),
        Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    )
    val barlow = FontFamily(Font(R.font.barlow_regular, FontWeight.Normal))
    val chakra = FontFamily(
        Font(R.font.chakra_petch_medium, FontWeight.Medium),
        Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
    )
    val gloock = FontFamily(Font(R.font.gloock_regular, FontWeight.Normal))
    val nunito = variable(R.font.nunito, 400, 600, 800)
    val franklin = variable(R.font.libre_franklin, 400, 500, 700)
    val fredoka = variable(R.font.fredoka, 400, 500, 600)

    private fun variable(res: Int, vararg weights: Int) = FontFamily(
        weights.map { w -> Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
    )
}
