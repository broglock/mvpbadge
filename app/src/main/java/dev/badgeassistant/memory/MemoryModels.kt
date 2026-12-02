package dev.badgeassistant.memory

import com.google.gson.Gson
import com.google.gson.JsonParseException

/** Who said a transcript line: the owner, the person they're meeting, unknown, or a recorded talk. */
enum class Speaker { OWNER, OTHER, UNCLEAR, TALK }

data class Segment(val speaker: Speaker, val text: String, val startMs: Long, val endMs: Long)

/** One conversation with a person. [raw] is saved first; the rest arrives when Claude has summarised it. */
data class Meeting(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val raw: List<Segment>,
    val cleaned: List<Segment>? = null,
    val summary: String? = null,
    val pendingSummary: Boolean = true,
    /** Failed summary attempts; retries stop after a few so a broken transcript isn't resent forever. */
    val summaryAttempts: Int = 0,
)

data class Person(
    val id: String,
    val name: String,
    val detail: String?,
    val note: String,
    val summary: String,
    val createdMs: Long,
    val lastMetMs: Long,
    val meetings: List<Meeting>,
)

/** A recorded talk or session. */
data class Recording(
    val id: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val audioPath: String,
    val raw: List<Segment>,
    val summary: String?,
    val keyPoints: List<String>,
    val takeaways: List<String>,
    val pendingSummary: Boolean = true,
    val summaryAttempts: Int = 0,
)

/** Everything the badge remembers about people and talks. */
data class Memory(
    val people: List<Person> = emptyList(),
    val recordings: List<Recording> = emptyList(),
    /** People close to the owner (People → Close to me). */
    val contacts: List<CloseContact> = emptyList(),
)

/** JSON for [Memory]. Gson ignores Kotlin defaults, so missing lists are filled in after decoding. */
object MemoryCodec {
    private val gson = Gson()

    fun encode(m: Memory): String = gson.toJson(m)

    /** Lenient: anything unreadable becomes an empty [Memory]. */
    fun decode(json: String): Memory = decodeOrNull(json) ?: Memory()

    /** Strict: blank is an empty [Memory], but unreadable JSON is null, so the caller can keep the original. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS") // Gson can leave non-null Kotlin fields null
    fun decodeOrNull(json: String): Memory? {
        if (json.isBlank()) return Memory()
        val m = try {
            gson.fromJson(json, Memory::class.java)
        } catch (e: JsonParseException) {
            null
        } catch (e: IllegalStateException) {
            null
        } ?: return null
        return Memory(
            people = (m.people ?: emptyList()).map { p ->
                p.copy(meetings = (p.meetings ?: emptyList()).map { it.copy(raw = it.raw ?: emptyList()) })
            },
            recordings = (m.recordings ?: emptyList()).map {
                it.copy(raw = it.raw ?: emptyList(), keyPoints = it.keyPoints ?: emptyList(), takeaways = it.takeaways ?: emptyList())
            },
            contacts = (m.contacts ?: emptyList()).map { it.copy(surname = it.surname ?: "", relation = it.relation ?: "", notes = it.notes ?: "") },
        )
    }
}
