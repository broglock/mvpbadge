package dev.badgeassistant.memory

import dev.badgeassistant.core.Command
import dev.badgeassistant.core.CommandMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseContactsTest {
    private val anna = CloseContact("a", "Anna", "Smith", "my wife", "husband jokes, pickleball, compliment her perfect home")
    private val keith = CloseContact("k", "Keith", "", "my neighbour", "lucky to have such a great neighbour")
    private val all = listOf(anna, keith)

    @Test fun relationOrSurnameRequired() {
        assertEquals(anna, ContactMatch.find(Command.Meet("Anna", "wife"), all))
        assertEquals(anna, ContactMatch.find(Command.Meet("Anna Smith", null), all))
        assertNull(ContactMatch.find(Command.Meet("Anna", null), all))
        assertNull(ContactMatch.find(Command.Meet("Anna Brady", null), all))
        assertEquals(keith, ContactMatch.find(Command.Meet("Keith", "neighbor"), all))
        assertNull(ContactMatch.find(Command.Meet("Anna", "neighbour"), all))
    }

    @Test fun spokenIntroductionsReachTheContact() {
        listOf("Anna, my wife.", "this is my wife, Anna", "meet my wife Anna", "say hi to Keith, my neighbour").forEach { said ->
            val meet = CommandMatcher.match(said) as Command.Meet
            assertTrue(said, ContactMatch.find(meet, all) != null)
        }
        assertNull(ContactMatch.find(CommandMatcher.match("this is Anna") as Command.Meet, all))
    }

    @Test fun greetingPromptRules() {
        val p = GreetingPrompt.context(anna, recent = listOf("Hi Anna, pickleball champ!"))
        listOf(anna.notes, "my wife", "one or two short spoken sentences", "affectionate", "never mean", "do not read these notes out",
            "Hi Anna, pickleball champ!").forEach { assertTrue(it, p.contains(it)) }
    }

    @Test fun addEditDelete() {
        var m = Memory()
        m = m.withContact(anna)
        m = m.withContact(anna.copy(notes = "new notes"))
        assertEquals(listOf("new notes"), m.contacts.map { it.notes })
        m = m.withoutContact("a")
        assertTrue(m.contacts.isEmpty())
    }

    @Test fun inLawsAndPetsMatchTheirSavedRelation() {
        val mark = CloseContact("m", "Mark", "", "my son-in-law", "notes")
        val rex = CloseContact("r", "Rex", "", "my dog", "notes")
        assertEquals(mark, ContactMatch.find(CommandMatcher.match("this is my son in law Mark") as Command.Meet, listOf(mark, rex)))
        assertEquals(rex, ContactMatch.find(CommandMatcher.match("meet my dog Rex") as Command.Meet, listOf(mark, rex)))
        assertNull(ContactMatch.find(Command.Meet("Mark", "son"), listOf(mark))) // a son isn't a son-in-law
    }
}
