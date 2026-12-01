package dev.badgeassistant.scan

import android.content.Context
import dev.badgeassistant.android.L
import dev.badgeassistant.settings.WatchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Proactive background scanning. When on, it runs a short [TrackerScan] every few minutes and
 * reports the worst thing it sees, so a high-risk device (one in pairing mode, or a tracker that
 * keeps following) is caught without the owner opening the app. A found HIGH stays "unacknowledged"
 * until the owner opens the scan screen, which is what the service turns into a notification.
 *
 * It reuses the one [TrackerScan], so opening the scan screen and watching share the same results.
 * Owner, 2026-12-01: "we need these proactive scans in order to determine high risk/threat."
 */
class ProactiveWatch(
    private val context: Context,
    private val scan: TrackerScan,
    private val scope: CoroutineScope,
    private val store: WatchStore,
) {
    data class Alert(val severity: Severity, val count: Int, val headline: String, val atMs: Long)

    private val _alert = MutableStateFlow<Alert?>(null)
    /** The current unacknowledged high/medium finding, or null. */
    val alert: StateFlow<Alert?> = _alert

    private var loop: Job? = null

    val enabled: StateFlow<Boolean> = store.enabled

    /** Idempotent: starts the background loop that scans while [WatchStore] is on. */
    fun start() {
        if (loop != null) return
        loop = scope.launch {
            while (isActive) {
                if (store.enabled.value && !scan.running.value) {
                    scan.start()
                    delay(SCAN_MS)
                    if (scan.running.value) scan.stop()
                    review()
                    delay(store.intervalMs())
                } else {
                    delay(IDLE_MS)
                }
            }
        }
    }

    private fun review() {
        val sev = scan.topSeverity()
        if (sev == Severity.HIGH || sev == Severity.MEDIUM) {
            val worst = scan.at(sev)
            val headline = worst.firstOrNull()?.let { Risk.assess(it).reasons.firstOrNull() } ?: "Something nearby needs a look."
            val a = Alert(sev, worst.size, headline, System.currentTimeMillis())
            // only replace a lower-severity or stale alert; keep an unacknowledged HIGH in place
            val cur = _alert.value
            if (cur == null || sev.ordinal < cur.severity.ordinal || System.currentTimeMillis() - cur.atMs > store.intervalMs()) {
                _alert.value = a
                L.i("watch: ${sev.label} - ${worst.size} device(s): $headline")
            }
        }
    }

    /** The owner has seen the scan screen: clear the standing alert. */
    fun acknowledge() {
        _alert.value = null
    }

    private companion object {
        const val SCAN_MS = 20_000L
        const val IDLE_MS = 5_000L
    }
}
