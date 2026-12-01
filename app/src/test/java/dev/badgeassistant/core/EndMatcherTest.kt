package dev.badgeassistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndMatcherTest {
    @Test fun closingRepliesEndTheSession() {
        listOf(
            "thanks", "thank you", "no thanks", "no thank you", "that's all", "that is all", "that's it",
            "stop", "goodbye", "bye", "okay bye", "ok thanks bye", "I'm done", "nothing else",
            "never mind", "I don't need anything thanks", "that's all for now, thank you", "Thanks!",
        ).forEach { assertTrue(it, EndMatcher.matches(it)) }
    }

    @Test fun questionsThatMentionThanksDoNotEndIt() {
        listOf(
            "thanks, what's the weather tomorrow", "tell me a joke", "how are you", "stop the music and tell me the time",
            "what does goodbye mean in french", "no", "okay", "",
        ).forEach { assertFalse(it, EndMatcher.matches(it)) }
    }
}
