package dev.badgeassistant.content

import android.content.Context
import java.io.File

/**
 * Where the badge's content comes from. A file the app has fetched from the public repo wins over
 * the copy built into the APK, so a new clip is a small download instead of a new build. Paths are
 * the same as the asset paths, for example "clips/clips.json".
 */
class ContentStore(private val context: Context) {
    private val root = File(context.filesDir, "content")

    fun file(path: String): File {
        require(!path.contains("..") && !path.startsWith("/")) { "bad content path: $path" }
        return File(root, path)
    }

    fun has(path: String): Boolean = file(path).isFile

    /** The fetched copy if there is one, otherwise the copy packaged in the APK. */
    fun bytes(path: String): ByteArray =
        if (has(path)) file(path).readBytes() else context.assets.open(path).readBytes()

    fun text(path: String): String = bytes(path).decodeToString()

    /** Writes through a .part file, so a cut-off download never replaces a good copy. */
    fun write(path: String, data: ByteArray) {
        val target = file(path)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        part.writeBytes(data)
        if (target.exists()) target.delete()
        check(part.renameTo(target)) { "could not move $path into place" }
    }
}
