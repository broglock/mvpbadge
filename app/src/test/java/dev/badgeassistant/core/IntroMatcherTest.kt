package dev.badgeassistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroMatcherTest {
    @Test fun matchesWhoAreYouVariants() {
        listOf(
            "who are you", "Who are you?", "hey LiLi, who are you?", "so who are you exactly",
            "introduce yourself", "what are you", "Who's this?", "Leeroy who are you again",
        ).forEach { assertTrue(it, IntroMatcher.matches(it)) }
    }

    @Test fun rejectsLongerQuestions() {
        listOf("who are you voting for", "who are your favourite bands", "tell me a joke", "")
            .forEach { assertFalse(it, IntroMatcher.matches(it)) }
    }
}
