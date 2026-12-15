package dev.badgeassistant.content

import dev.badgeassistant.content.ContentUpdater.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentUpdaterTest {
    private val clips = Entry("clips/clips.json", "app/src/main/assets/clips/clips.json", "aaa", 400)
    private val figure = Entry("clips/my_figure.avi", "app/src/main/assets/clips/my_figure.avi", "bbb", 225040)

    @Test fun fetchesWhatIsNotCached() {
        val stale = ContentUpdater.stale(listOf(clips, figure)) { null }
        assertEquals(listOf(clips, figure), stale)
    }

    @Test fun skipsFilesAlreadyHeld() {
        val held = mapOf("clips/clips.json" to "aaa", "clips/my_figure.avi" to "bbb")
        assertTrue(ContentUpdater.stale(listOf(clips, figure)) { held[it] }.isEmpty())
    }

    @Test fun fetchesAFileWhoseContentChanged() {
        val held = mapOf("clips/clips.json" to "aaa", "clips/my_figure.avi" to "old")
        assertEquals(listOf(figure), ContentUpdater.stale(listOf(clips, figure)) { held[it] })
    }

    @Test fun checksumsAreOverDataNotNames() {
        assertEquals(ContentUpdater.sha256("hello".toByteArray()), ContentUpdater.sha256("hello".toByteArray()))
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            ContentUpdater.sha256("hello".toByteArray()),
        )
    }
}
