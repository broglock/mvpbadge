package dev.badgeassistant.badge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Brings the avatar back after the badge has been parked on its own video for [minutes]
 * (0 = never). A second side press on the badge blanks its screen and sends nothing to the phone
 * (docs/zrun-protocol.md section 17), so the owner cannot get the avatar back from the badge itself.
 * Each park starts a fresh timer; unparking early or changing the setting cancels the running one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun CoroutineScope.launchParkTimer(
    parked: StateFlow<Boolean>,
    minutes: StateFlow<Int>,
    unpark: (String) -> Unit,
): Job = launch {
    combine(parked, minutes) { p, m -> p to m }.collectLatest { (p, m) ->
        if (p && m > 0) {
            delay(m * 60_000L)
            unpark("return-to-avatar timer")
        }
    }
}
