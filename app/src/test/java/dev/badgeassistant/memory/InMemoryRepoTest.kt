package dev.badgeassistant.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class InMemoryRepoTest {
    @Test fun updatePublishes() {
        val repo = InMemoryRepo()
        val p = Person("p1", "John", null, "", "", 1, 1, emptyList())
        repo.update { it.copy(people = listOf(p)) }
        assertEquals(listOf(p), repo.memory.value.people)
    }
}
