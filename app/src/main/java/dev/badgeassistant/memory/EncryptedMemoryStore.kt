package dev.badgeassistant.memory

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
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
 * [MemoryRepo] kept in `filesDir/memory.enc`, encrypted with an AES/GCM key that never leaves the
 * Android Keystore (alias [ALIAS]), like the API key. File layout: 12-byte IV, then ciphertext.
 * Writes happen in the background, newest state wins, through a temp file and a rename.
 */
class EncryptedMemoryStore(context: Context, private val scope: CoroutineScope) : MemoryRepo {
    private val file = File(context.filesDir, "memory.enc")
    private val _memory = MutableStateFlow(load())
    override val memory: StateFlow<Memory> = _memory
    private val writing = Mutex()

    override fun update(change: (Memory) -> Memory) {
        val next = synchronized(this) { change(_memory.value).also { _memory.value = it } }
        scope.launch(Dispatchers.IO) { writing.withLock { if (_memory.value === next) save(next) } }
    }

    private fun load(): Memory {
        if (!file.exists()) return Memory()
        return runCatching {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
            MemoryCodec.decode(String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8))
        }.onFailure { L.w("memory: could not read the store", it) }.getOrDefault(Memory())
    }

    private fun save(m: Memory) {
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = cipher.doFinal(MemoryCodec.encode(m).toByteArray(Charsets.UTF_8))
            val tmp = File(file.parentFile, "memory.enc.tmp")
            tmp.writeBytes(cipher.iv + data)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { L.w("memory: could not save the store", it) }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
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
