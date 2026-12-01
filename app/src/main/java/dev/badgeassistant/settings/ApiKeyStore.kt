package dev.badgeassistant.settings

interface ApiKeyStore {
    fun get(): String?
    fun set(key: String)
    fun clear()
}
