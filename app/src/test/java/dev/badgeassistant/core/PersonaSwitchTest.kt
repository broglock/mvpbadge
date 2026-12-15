package dev.badgeassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonaSwitchTest {
    @Test fun leadingNameSwitchesWithTheRestAsTheQuestion() {
        assertEquals(Persona.LEEROY to "what do you think?", PersonaSwitch.leading("Leeroy, what do you think?"))
        assertEquals(Persona.LILI to "tell me about John.", PersonaSwitch.leading("Lily tell me about John."))
    }

    @Test fun nameAloneSwitchesWithNothingToAnswerYet() {
        assertEquals(Persona.LEEROY to "", PersonaSwitch.leading("Leroy."))
    }

    @Test fun nameInsideASentenceIsNotASwitch() {
        assertNull(PersonaSwitch.leading("I told Leeroy about it"))
        assertNull(PersonaSwitch.leading("what's the weather"))
    }
}
