package dev.badgeassistant.content

import dev.badgeassistant.android.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Fetches the badge's content from the public repo (tools/content/build_manifest.py writes the
 * manifest it reads). Only files whose checksum differs from the cached copy are downloaded, so a
 * check costs one small request when nothing has changed. Code changes still need a new APK.
 */
class ContentUpdater(
    private val store: ContentStore,
    private val scope: CoroutineScope,
    private val baseUrl: String = DEFAULT_BASE,
) {
    data class Entry(val path: String, val source: String, val sha256: String, val bytes: Long)

    sealed interface Status {
        data object Idle : Status
        data object Checking : Status
        data class Downloading(val done: Int, val total: Int) : Status
        data class Updated(val files: Int) : Status
        data object UpToDate : Status
        data class Failed(val reason: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    /** Checks once; [onChanged] runs only when something was actually downloaded. */
    fun check(onChanged: () -> Unit = {}) {
        if (_status.value is Status.Checking || _status.value is Status.Downloading) return
        scope.launch {
            _status.value = Status.Checking
            val result = runCatching { withContext(Dispatchers.IO) { update() } }
            _status.value = result.fold(
                onSuccess = { n -> if (n > 0) Status.Updated(n) else Status.UpToDate },
                onFailure = { Status.Failed(it.message ?: it.javaClass.simpleName) },
            )
            L.i("content update: ${_status.value}")
            if (result.getOrDefault(0) > 0) onChanged()
        }
    }

    private fun update(): Int {
        val entries = parse(get(baseUrl + MANIFEST).decodeToString())
        val wanted = stale(entries) { path ->
            store.file(path).takeIf { it.isFile }?.let { sha256(it.readBytes()) }
        }
        wanted.forEachIndexed { i, entry ->
            _status.value = Status.Downloading(i, wanted.size)
            val data = get(baseUrl + entry.source)
            val got = sha256(data)
            check(got == entry.sha256) { "${entry.path}: checksum mismatch" }
            store.write(entry.path, data)
            L.i("content: fetched ${entry.path} (${data.size} bytes)")
        }
        return wanted.size
    }

    private fun get(url: String): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            requestMethod = "GET"
        }
        try {
            val code = connection.responseCode
            check(code == HttpURLConnection.HTTP_OK) { "$url: HTTP $code" }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Raw files on the repo's default branch; the repo has to be public for this to work. */
        const val DEFAULT_BASE = "https://raw.githubusercontent.com/broglock/mvpbadge/main/"
        const val MANIFEST = "content/manifest.json"

        /** The manifest entries the cache doesn't already hold, by checksum rather than by date. */
        fun stale(entries: List<Entry>, cached: (String) -> String?): List<Entry> =
            entries.filter { cached(it.path) != it.sha256 }

        fun parse(json: String): List<Entry> {
            val files = JSONObject(json).getJSONArray("files")
            return (0 until files.length()).map { i ->
                val o = files.getJSONObject(i)
                Entry(o.getString("path"), o.getString("source"), o.getString("sha256"), o.optLong("bytes"))
            }
        }

        fun sha256(data: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    }
}
