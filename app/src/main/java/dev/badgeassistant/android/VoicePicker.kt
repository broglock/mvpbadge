package dev.badgeassistant.android

import dev.badgeassistant.core.VoiceGender

data class VoiceInfo(val name: String, val locale: String, val networkRequired: Boolean)

/** Chooses an installed TTS voice for a persona's gender. Null means "use the engine default". */
object VoicePicker {
    private val FEMALE = listOf("en-us-x-tpf-local", "en-us-x-sfg-local", "en-us-x-iob-local")
    private val MALE = listOf("en-us-x-iom-local", "en-us-x-tpd-local", "en-us-x-iol-local")

    fun pick(available: List<VoiceInfo>, gender: VoiceGender): String? {
        val names = available.map { it.name }.toSet()
        val table = if (gender == VoiceGender.FEMALE) FEMALE else MALE
        table.firstOrNull { it in names }?.let { return it }
        return available.firstOrNull { it.locale.equals("en-US", ignoreCase = true) && !it.networkRequired }?.name
    }
}
