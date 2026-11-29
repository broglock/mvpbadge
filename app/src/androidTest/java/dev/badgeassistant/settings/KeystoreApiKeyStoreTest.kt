package dev.badgeassistant.settings

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeystoreApiKeyStoreTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = KeystoreApiKeyStore(context)

    @After fun cleanUp() { store.clear() }

    @Test fun roundTrip() {
        store.set("sk-test-123")
        assertEquals("sk-test-123", KeystoreApiKeyStore(context).get())
    }

    @Test fun clearRemoves() {
        store.set("sk-test-123")
        store.clear()
        assertNull(store.get())
    }

    @Test fun storedValueIsNotPlaintext() {
        store.set("sk-test-123")
        val raw = context.getSharedPreferences("secure", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("sk-test-123"))
    }
}
