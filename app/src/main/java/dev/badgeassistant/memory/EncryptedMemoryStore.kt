package dev.badgeassistant.memory

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.badgeassistant.android.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * [MemoryRepo] kept in `memory.enc`, encrypted with an AES/GCM key that never leaves the Android
 * Keystore (alias [ALIAS]), like the API key. File layout: 12-byte IV, then ciphertext.
 *
 * Writes go in the background through [AtomicFile] (synced to disk, then renamed), newest state
 * wins. A store that can't be read is moved aside as `memory.enc.bad-<time>` before anything new is
 * written, so one bad read never wipes everything.
 */
class EncryptedMemoryStore(
    context: Context,
    private val scope: CoroutineScope,
    dir: File = context.filesDir,
) : MemoryRepo {
    private val path = File(dir, "memory.enc")
    private val file = AtomicFile(path)
    private val _memory = MutableStateFlow(load())
    override val memory: StateFlow<Memory> = _memory
    private val writing = Mutex()

    override fun update(change: (Memory) -> Memory) {
        val next = synchronized(this) { change(_memory.value).also { _memory.value = it } }
        scope.launch(Dispatchers.IO) { writing.withLock { if (_memory.value === next) save(next) } }
    }

    private fun load(): Memory {
        if (!path.exists()) return Memory()
        val loaded = runCatching {
            val key = existingKey() ?: error("the store's key is missing")
            val bytes = file.readFully()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_BYTES))
            MemoryCodec.decodeOrNull(String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8))
                ?: error("the store's contents don't parse")
        }
        loaded.exceptionOrNull()?.let { e ->
            val aside = File(path.parentFile, "memory.enc.bad-${System.currentTimeMillis()}")
            val moved = path.renameTo(aside)
            L.w("memory: could not read the store (${e.message}); kept it as ${aside.name} (moved=$moved)", e)
        }
        return loaded.getOrDefault(Memory())
    }

    private fun save(m: Memory) {
        val stream = runCatching { file.startWrite() }.getOrElse { L.w("memory: could not open the store", it); return }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = cipher.doFinal(MemoryCodec.encode(m).toByteArray(Charsets.UTF_8))
            stream.write(cipher.iv)
            stream.write(data)
            file.finishWrite(stream)
        } catch (e: Throwable) {
            file.failWrite(stream)
            L.w("memory: could not save the store", e)
        }
    }

    private fun existingKey(): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    /** The key, created on first use. (A missing key with an existing store is handled in [load].) */
    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ALIAS = "badge_memory"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
