package dev.badgeassistant.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCodecTest {
    private val segs = listOf(
        Segment(Speaker.OWNER, "hi I'm David", 0, 1_000),
        Segment(Speaker.OTHER, "I'm John from Contoso", 1_000, 4_000),
        Segment(Speaker.UNCLEAR, "mm", 4_000, 4_500),
        Segment(Speaker.TALK, "welcome", 5_000, 6_000),
    )

    @Test fun roundTripKeepsEverything() {
        val m = Memory(
            people = listOf(
                Person(
                    "p1", "John", "Contoso", "Works on Sentinel", "Sentinel at Contoso", 10, 20,
                    listOf(
                        Meeting("m1", 10, 15, segs, cleaned = segs.take(2), summary = "met at booth", pendingSummary = false),
                        Meeting("m2", 18, 20, segs.take(1)),
                    ),
                ),
            ),
            recordings = listOf(
                Recording("r1", "Zero Trust keynote", 100, 200, "/x/r1.m4a", segs, "about zero trust", listOf("a", "b"), listOf("c"), false),
            ),
        )
        assertEquals(m, MemoryCodec.decode(MemoryCodec.encode(m)))
    }

    // C3: the store must tell "nothing stored" from "can't read it", or it overwrites everything
    @Test fun strictDecodeTellsCorruptFromEmpty() {
        assertEquals(Memory(), MemoryCodec.decodeOrNull(""))
        assertEquals(null, MemoryCodec.decodeOrNull("{not json"))
        assertEquals(null, MemoryCodec.decodeOrNull("[1,2,3]"))
        val m = Memory(people = listOf(Person("p", "John", null, "", "", 1, 1, emptyList())))
        assertEquals(m, MemoryCodec.decodeOrNull(MemoryCodec.encode(m)))
    }

    @Test fun corruptOrBlankDecodesToEmpty() {
        assertEquals(Memory(), MemoryCodec.decode(""))
        assertEquals(Memory(), MemoryCodec.decode("{not json"))
    }

    @Test fun oldJsonHasNoContacts() {
        assertTrue(MemoryCodec.decode("""{"people":[],"recordings":[]}""").contacts.isEmpty())
        val m = Memory(contacts = listOf(CloseContact("a", "Anna", "", "my wife", "notes")))
        assertEquals(m, MemoryCodec.decode(MemoryCodec.encode(m)))
    }
}
