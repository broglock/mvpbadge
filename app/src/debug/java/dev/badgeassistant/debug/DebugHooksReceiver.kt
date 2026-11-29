package dev.badgeassistant.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.badgeassistant.AssistantGraph
import dev.badgeassistant.android.L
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
        }
    }
}
