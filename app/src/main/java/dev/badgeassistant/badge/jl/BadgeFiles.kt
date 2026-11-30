package dev.badgeassistant.badge.jl

import com.jieli.jl_filebrowse.FileBrowseManager
import com.jieli.jl_filebrowse.bean.FileStruct
import com.jieli.jl_filebrowse.bean.SDCardBean
import com.jieli.jl_filebrowse.interfaces.DeleteCallback
import com.jieli.jl_filebrowse.interfaces.FileObserver
import com.jieli.jl_filebrowse.util.DeviceChoseUtil
import dev.badgeassistant.android.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The badge's own media folder "BAG" on its "SD Card 1" storage (docs/zrun-protocol.md 4.1),
 * through JieLi's public FileBrowseManager: list and delete what ZRun or we uploaded.
 */
class BadgeFiles {
    private val browse get() = FileBrowseManager.getInstance()

    private fun storage(): SDCardBean? =
        browse.onlineDev.firstOrNull { it.name.contains("SD Card 1") } ?: DeviceChoseUtil.getTargetDev()

    /** Lists the current folder's entries (all pages). */
    private suspend fun readCurrent(store: SDCardBean, start: () -> Int): List<FileStruct>? {
        val pages = Channel<List<FileStruct>>(Channel.UNLIMITED)
        val done = CompletableDeferred<Boolean>()
        val observer = object : FileObserver {
            override fun onFileReceiver(list: List<FileStruct>) { pages.trySend(list) }
            override fun onFileReadStop(end: Boolean) { done.complete(true) }
            override fun onFileReadStart() {}
            override fun onFileReadFailed(code: Int) { L.w("badge files: read failed $code"); done.complete(false) }
            override fun onSdCardStatusChange(list: List<SDCardBean>) {}
            override fun OnFlayCallback(ok: Boolean) {}
        }
        browse.addFileObserver(observer)
        try {
            val r = withContext(Dispatchers.Main) { start() }
            if (r != 0) L.i("badge files: browse call returned $r")
            if (withTimeoutOrNull(8_000) { done.await() } != true) return null
            val all = mutableListOf<FileStruct>()
            while (true) all += pages.tryReceive().getOrNull() ?: break
            return all
        } finally {
            browse.removeFileObserver(observer)
        }
    }

    /** The files in the badge's BAG folder, or null if it could not be read. */
    suspend fun listMedia(): List<FileStruct>? {
        val store = storage() ?: return null.also { L.w("badge files: no storage") }
        // Always start from the root listing: a second read inside BAG returns nothing new.
        val inBag = browse.getCurrentReadFile(store)?.name.equals(FOLDER, ignoreCase = true)
        val root = readCurrent(store) { if (inBag) browse.backBrowse(store) else browse.loadMore(store) } ?: return null
        val bag = root.firstOrNull { !it.isFile && it.name.equals(FOLDER, ignoreCase = true) }
            ?: return emptyList<FileStruct>().also { L.i("badge files: no $FOLDER folder (root: ${root.map { it.name }})") }
        return readCurrent(store) { browse.appenBrowse(bag, store) }?.filter { it.isFile }
    }

    /** Deletes [files] from the badge; returns how many were deleted. */
    suspend fun delete(files: List<FileStruct>): Int {
        if (files.isEmpty()) return 0
        val store = storage() ?: return 0
        var ok = 0
        val done = CompletableDeferred<Unit>()
        val r = withContext(Dispatchers.Main) {
            browse.deleteFile(store, files, false, object : DeleteCallback {
                override fun onSuccess(f: FileStruct) { ok++; L.i("badge files: deleted ${f.name}") }
                override fun onError(code: Int, f: FileStruct) { L.w("badge files: delete ${f.name} failed $code") }
                override fun onFinish() { done.complete(Unit) }
            })
        }
        if (r != 0) L.w("badge files: deleteFile returned $r")
        withTimeoutOrNull(15_000) { done.await() }
        return ok
    }

    private companion object {
        const val FOLDER = "BAG"
    }
}
