package dev.badgeassistant.memory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EncryptedMemoryStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.filesDir, "memory-test").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun store() = EncryptedMemoryStore(context, scope, dir)
    private val john = Person("p", "John", "Contoso", "note", "s", 1, 2, emptyList())

    @Before fun clean() { dir.listFiles()?.forEach { it.delete() } }
    @After fun cleanUp() { dir.listFiles()?.forEach { it.delete() } }

    private fun waitForWrite() = Thread.sleep(500)

    @Test fun roundTripsEncrypted() {
        store().update { it.copy(people = listOf(john)) }
        waitForWrite()
        val raw = File(dir, "memory.enc").readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("Contoso")) // not plaintext
        assertEquals(listOf(john), store().memory.value.people)
    }

    // C3: an unreadable store is moved aside, never overwritten by the next change
    @Test fun unreadableStoreIsKeptAsideNotOverwritten() {
        val garbage = ByteArray(64) { it.toByte() }
        File(dir, "memory.enc").writeBytes(garbage)
        val s = store()
        assertEquals(Memory(), s.memory.value)
        s.update { it.copy(people = listOf(john)) }
        waitForWrite()
        val aside = dir.listFiles()!!.filter { it.name.startsWith("memory.enc.bad-") }
        assertEquals(1, aside.size)
        assertArrayEquals(garbage, aside.single().readBytes())
        assertTrue(File(dir, "memory.enc").exists())
        assertEquals(listOf(john), store().memory.value.people)
    }
}
