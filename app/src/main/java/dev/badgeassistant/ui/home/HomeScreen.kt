package dev.badgeassistant.ui.home

import androidx.compose.runtime.Composable
import dev.badgeassistant.badge.AvatarFrames

/** The main page in the style picked in Settings. */
@Composable
fun HomeScreen(style: HomeStyle, frames: AvatarFrames, model: HomeModel, actions: HomeActions) {
    when (style) {
        HomeStyle.COG -> CogHome(frames, model, actions)
        HomeStyle.NETRUNNER -> NetrunnerHome(frames, model, actions)
        HomeStyle.INK -> InkHome(frames, model, actions)
        HomeStyle.CONSOLE -> ConsoleHome(frames, model, actions)
        HomeStyle.POCKET -> PocketHome(frames, model, actions)
    }
}
