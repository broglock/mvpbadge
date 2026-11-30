package dev.badgeassistant.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.badgeassistant.AssistantGraph
import dev.badgeassistant.android.L
import dev.badgeassistant.badge.BadgeProbe
import dev.badgeassistant.core.Persona

/**
 * Debug builds only. Drive the app from the PC, e.g.
 * adb shell am broadcast -a dev.badgeassistant.ASK -p dev.badgeassistant --es text "Hello"
 */
class DebugHooksReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = AssistantGraph.get(context)
        val persona = when (intent.getStringExtra("persona")?.lowercase()) {
            "lili" -> Persona.LILI
            "leeroy" -> Persona.LEEROY
            else -> null
        }
        val text = intent.getStringExtra("text").orEmpty()
        L.i("debug hook: ${intent.action?.substringAfterLast('.')}")
        when (intent.action) {
            "dev.badgeassistant.ASK" -> graph.ask(text, persona)
            "dev.badgeassistant.SAY" -> graph.say(text)
            "dev.badgeassistant.LISTEN" -> graph.trigger(persona)
            "dev.badgeassistant.TAP" -> graph.badge.simulateTap()
            "dev.badgeassistant.CANCEL" -> graph.conversation.cancel()
            "dev.badgeassistant.INTRO" -> graph.playIntro()
            "dev.badgeassistant.STATE" ->
                L.i("STATE ${graph.conversation.persona.value.displayName} ${graph.conversation.state.value}")
            else -> badge(context, intent)
        }
    }

    /**
     * Real-badge proof of concept (docs/zrun-protocol.md). Examples:
     * adb shell am broadcast -a dev.badgeassistant.BADGE_CONNECT -p dev.badgeassistant [--es mac 36:83:00:00:10:D3] [--ez bind false]
     * adb shell am broadcast -a dev.badgeassistant.BADGE_CAMERA -p dev.badgeassistant --ez on true
     * adb shell am broadcast -a dev.badgeassistant.BADGE_FRAME -p dev.badgeassistant --es text THINKING
     * adb shell am broadcast -a dev.badgeassistant.BADGE_FRAMES -p dev.badgeassistant --ei rounds 3 --ei quality 50
     * adb shell am broadcast -a dev.badgeassistant.BADGE_MIC -p dev.badgeassistant --ei seconds 4 --ei aitype 2
     */
    private fun badge(context: Context, intent: Intent) {
        val probe = BadgeProbe.get(context)
        when (intent.action) {
            "dev.badgeassistant.BADGE_CONNECT" -> probe.run("connect") {
                probe.connect(intent.getStringExtra("mac"), intent.getBooleanExtra("bind", true))
            }
            "dev.badgeassistant.BADGE_INFO" -> probe.run("info") { probe.readInfo() }
            "dev.badgeassistant.BADGE_CAMERA" -> probe.run("camera") {
                if (intent.getBooleanExtra("on", true)) probe.cameraOpen() else probe.cameraClose()
            }
            "dev.badgeassistant.BADGE_FRAME" -> probe.run("frame") {
                probe.pushFrame(intent.getStringExtra("text") ?: "IDLE", intent.getIntExtra("quality", 60))
            }
            "dev.badgeassistant.BADGE_FRAMES" -> probe.run("frames") {
                probe.frameLoop(intent.getIntExtra("rounds", 2), intent.getIntExtra("quality", 60))
            }
            "dev.badgeassistant.BADGE_MIC" -> probe.run("mic") {
                probe.mic(intent.getIntExtra("seconds", 4), intent.getIntExtra("aitype", 2))
            }
            "dev.badgeassistant.BADGE_DISCONNECT" -> probe.run("disconnect") { probe.disconnect() }
        }
    }
}
