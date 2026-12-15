package dev.badgeassistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.badgeassistant.android.L
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.badgeassistant.listen.LiveMode
import kotlinx.coroutines.launch

/** Keeps the assistant alive with the phone in a pocket (foreground, microphone type). */
class AssistantService : LifecycleService() {
    private val graph by lazy { AssistantGraph.get(this) }

    override fun onCreate() {
        super.onCreate()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            L.w("service not started: microphone permission missing")
            stopSelf()
            return
        }
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Starting…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        graph.start()
        lifecycleScope.launch {
            graph.proactiveWatch.alert.collect { a -> if (a != null) alertNotification(a) else cancelAlert() }
        }
        lifecycleScope.launch {
            val liveHeader = graph.liveController.live
                .map { it?.let { l -> Triple(l.kind, l.title, l.startMs) } }
                .distinctUntilChanged()
            combine(graph.conversation.persona, graph.conversation.state, graph.realBadge.parked, liveHeader) { p, s, parked, live ->
                val text = when {
                    live?.first == LiveMode.MEETING -> "Meeting with ${live.second}"
                    live?.first == LiveMode.TALK -> "Recording"
                    parked -> "${p.displayName} · ${s.name.lowercase()} · badge on its video"
                    else -> "${p.displayName} · ${s.name.lowercase()}"
                }
                Triple(text, parked && live == null, live)
            }.collect { (text, parked, live) ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text, parked, live?.first, live?.third))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_TALK -> graph.trigger()
            ACTION_SHOW_AVATAR -> graph.realBadge.unpark("notification button")
            ACTION_STOP_LIVE -> graph.liveController.stop()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        graph.stop()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Assistant", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(ALERT_CHANNEL, "Tracker alerts", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun alertNotification(a: dev.badgeassistant.scan.ProactiveWatch.Alert) {
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_SCAN),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (a.severity == dev.badgeassistant.scan.Severity.HIGH) "High-risk device nearby" else "Something nearby to check"
        val n = NotificationCompat.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(a.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.headline))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(ALERT_ID, n)
    }

    private fun cancelAlert() {
        getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
    }

    private fun notification(text: String, parked: Boolean = false, live: LiveMode? = null, liveStart: Long? = null): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val talk = PendingIntent.getService(
            this, 1, Intent(this, AssistantService::class.java).setAction(ACTION_TALK), PendingIntent.FLAG_IMMUTABLE,
        )
        val showAvatar = PendingIntent.getService(
            this, 2, Intent(this, AssistantService::class.java).setAction(ACTION_SHOW_AVATAR), PendingIntent.FLAG_IMMUTABLE,
        )
        val stopLive = PendingIntent.getService(
            this, 4, Intent(this, AssistantService::class.java).setAction(ACTION_STOP_LIVE), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Badge Assistant")
            .setContentText(text)
            .setContentIntent(open)
            .apply {
                if (live != null && liveStart != null) {
                    // elapsed time, kept running by the system
                    setUsesChronometer(true).setWhen(liveStart).setShowWhen(true)
                    addAction(0, if (live == LiveMode.MEETING) "Stop conversation" else "Stop recording", stopLive)
                } else {
                    addAction(0, "Talk", talk)
                    if (parked) addAction(0, "Show avatar on badge", showAvatar)
                }
            }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "assistant"
        private const val ALERT_CHANNEL = "tracker_alerts"
        private const val NOTIFICATION_ID = 1
        private const val ALERT_ID = 2
        const val ACTION_TALK = "dev.badgeassistant.TALK"
        const val ACTION_SHOW_AVATAR = "dev.badgeassistant.SHOW_AVATAR"
        const val ACTION_STOP_LIVE = "dev.badgeassistant.STOP_LIVE"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, AssistantService::class.java))
        }
    }
}
