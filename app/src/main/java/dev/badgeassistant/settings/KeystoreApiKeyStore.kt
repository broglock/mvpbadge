package dev.badgeassistant.settings

import android.content.Context

/** Placeholder until Task 4 is implemented on a connected device. */
class KeystoreApiKeyStore(@Suppress("unused") private val context: Context) : ApiKeyStore {
    override fun get(): String? = TODO("Task 4")
    override fun set(key: String): Unit = TODO("Task 4")
    override fun clear(): Unit = TODO("Task 4")
}
