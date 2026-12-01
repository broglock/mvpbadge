package dev.badgeassistant.live

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.badgeassistant.memory.Person
import dev.badgeassistant.memory.RelativeTime
import dev.badgeassistant.memory.Segment
import dev.badgeassistant.memory.Speaker

/** The Claude prompts for meetings and recordings, and parsing of their JSON answers. */
object LivePrompts {
    private const val SPOKEN = "Plain spoken English, no lists, no emoji, no markdown."

    /** (system, user) for greeting someone the owner has met before. */
    fun opening(person: Person, nowMs: Long): Pair<String, String> {
        val when_ = RelativeTime.ago(nowMs, person.lastMetMs)
        val system = "You speak out loud through a small badge the owner wears, to a person the owner is meeting again. " +
            "They last talked $when_. Reply with one or two short sentences: a warm greeting that mentions roughly how long " +
            "it has been, and at most one question that follows up on what you know about them. $SPOKEN"
        val last = person.meetings.maxByOrNull { it.startMs }?.summary.orEmpty()
        val user = "Person: ${person.name}${person.detail?.let { " ($it)" } ?: ""}. Note: ${person.note}. Last conversation: $last"
        return system to user
    }

    /** (system, user) for one follow-up question during a pause. */
    fun question(personName: String, soFar: List<Segment>): Pair<String, String> {
        val system = "The owner of a small talking badge is chatting with $personName. There is a pause. " +
            "Write one short, friendly follow-up question the badge can ask $personName, based on the conversation so far. " +
            "Reply with the question only. $SPOKEN"
        return system to dialog(personName, soFar)
    }

    /**
     * (system, user) for a meeting's memory note. The dialog is not echoed back (that would run past
     * the output limit for long meetings); Claude returns word corrections that are applied to it.
     */
    fun meetingSummary(personName: String, existingNote: String?, raw: List<Segment>): Pair<String, String> {
        val system = "You read a speech-recognition transcript of a conversation between the owner (\"You\") and $personName " +
            "and write memory notes. Some lines may be labelled Unclear: work out from context who said them. " +
            "Reply with JSON only, in this form: {\"note\":\"who $personName is: company, role, what was talked about, " +
            "things to follow up on (merge in the existing note)\",\"summary\":\"one line\"," +
            "\"detail\":\"company or topic that tells this $personName apart, or null\"," +
            "\"speakers\":[\"you or them, one per numbered transcript line, in order\"]," +
            "\"corrections\":[{\"heard\":\"misrecognised words exactly as in the transcript\",\"fix\":\"what was meant\"}]}. " +
            "Only list corrections you are confident about. The speaker labels in the transcript are guesses from mic " +
            "loudness; decide each line's speaker from what is said."
        val numbered = raw.mapIndexed { i, seg -> "${i + 1}. " + dialog(personName, listOf(seg)) }.joinToString("\n")
        val user = "Existing note: ${existingNote?.ifBlank { "none" } ?: "none"}\nTranscript:\n" + numbered
        return system to user
    }

    data class MeetingResult(val cleaned: List<Segment>, val note: String, val summary: String, val detail: String?)

    /** Parses [meetingSummary]'s answer and applies its corrections to [raw]; null if it isn't usable. */
    fun parseMeeting(json: String, raw: List<Segment>): MeetingResult? {
        val o = obj(json) ?: return null
        val note = o.str("note") ?: return null
        val fixes = o.getAsJsonArray("corrections")?.mapNotNull { el ->
            val c = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val heard = c.str("heard")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            heard to (c.str("fix") ?: return@mapNotNull null)
        }.orEmpty()
        val speakers = o.getAsJsonArray("speakers")?.map { el -> el.takeIf { it.isJsonPrimitive }?.asString?.lowercase() }
            ?.takeIf { it.size == raw.size }
        val cleaned = raw.mapIndexed { i, seg ->
            val who = when (speakers?.get(i)) { "you" -> Speaker.OWNER; "them" -> Speaker.OTHER; else -> seg.speaker }
            seg.copy(speaker = who, text = fixes.fold(seg.text) { t, (heard, fix) -> t.replace(heard, fix) })
        }
        return MeetingResult(cleaned, note, o.str("summary").orEmpty(), o.str("detail")?.takeIf { it.isNotBlank() && it != "null" })
    }

    /** (system, user) for a talk's title, key points and takeaways. */
    fun recordingSummary(raw: List<Segment>): Pair<String, String> {
        val system = "You summarise the speech-recognition transcript of a talk or session the owner attended. " +
            "Read past obvious recognition errors but do not invent anything. Reply with JSON only, in this form: " +
            "{\"title\":\"short title of the talk\",\"summary\":\"one line\",\"keyPoints\":[\"...\"],\"takeaways\":[\"...\"]}"
        return system to raw.joinToString("\n") { it.text }
    }

    data class RecordingResult(val title: String, val summary: String, val keyPoints: List<String>, val takeaways: List<String>)

    fun parseRecording(json: String): RecordingResult? {
        val o = obj(json) ?: return null
        fun list(key: String) = o.getAsJsonArray(key)?.mapNotNull { el -> el.takeIf { it.isJsonPrimitive }?.asString } ?: emptyList()
        val title = o.str("title") ?: return null
        return RecordingResult(title, o.str("summary").orEmpty(), list("keyPoints"), list("takeaways"))
    }

    internal fun dialog(personName: String, segs: List<Segment>): String = segs.joinToString("\n") {
        val who = when (it.speaker) { Speaker.OWNER -> "You"; Speaker.OTHER -> personName; Speaker.UNCLEAR -> "Unclear"; Speaker.TALK -> "Speaker" }
        "$who: ${it.text}"
    }

    internal fun obj(text: String): JsonObject? {
        val a = text.indexOf('{')
        val b = text.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return runCatching { JsonParser.parseString(text.substring(a, b + 1)).asJsonObject }.getOrNull()
    }

    internal fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
}
