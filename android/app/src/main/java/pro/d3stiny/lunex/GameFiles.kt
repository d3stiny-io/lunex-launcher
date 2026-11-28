package pro.d3stiny.lunex

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject

object GameFiles {
    private const val PARALLEL = 4
    private const val MAX_FILE_BYTES = 256L * 1024 * 1024
    private const val MAX_INDEX_BYTES = 8L * 1024 * 1024

    private data class Item(val url: String, val dest: File, val sha1: String, val size: Long)

    suspend fun download(
        versionJson: File,
        gameRoot: File,
        report: (String, Long, Long, Long) -> Unit,
    ) {
        val resolved = JSONObject(NativeBridge.resolveVersion(versionJson.readText()))
        if (resolved.has("error")) error(resolved.getString("error"))

        val libraries = items(resolved.getJSONArray("libraries"), File(gameRoot, "libraries")) { o ->
            o.getString("path")
        }
        fetchAll("Libraries", libraries, report)

        val assetsDir = File(gameRoot, "assets")
        val index = resolved.getJSONObject("asset_index")
        val indexFile = File(File(assetsDir, "indexes"), index.getString("id") + ".json")
        fetchOne(
            index.getString("url"),
            indexFile,
            index.getString("sha1"),
            index.getLong("size"),
            MAX_INDEX_BYTES,
        )

        val parsed = JSONObject(NativeBridge.parseAssetIndex(indexFile.readText()))
        if (parsed.has("error")) error(parsed.getString("error"))
        val assets = items(parsed.getJSONArray("downloads"), File(assetsDir, "objects")) { o ->
            val hash = o.getString("hash")
            hash.substring(0, 2) + "/" + hash
        }
        fetchAll("Assets", assets, report)
    }

    private fun items(array: JSONArray, dir: File, relative: (JSONObject) -> String): List<Item> =
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val dest = File(dir, relative(o))
            require(dest.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                "Unsafe file path"
            }
            val sha1 = if (o.has("sha1")) o.getString("sha1") else o.getString("hash")
            Item(o.getString("url"), dest, sha1, o.getLong("size"))
        }

    private suspend fun fetchAll(
        stage: String,
        all: List<Item>,
        report: (String, Long, Long, Long) -> Unit,
    ) {
        val pending = all.filter { !(it.dest.isFile && it.dest.length() == it.size) }
        val total = pending.sumOf { it.size }
        val start = System.nanoTime()
        val lock = Any()
        var done = 0L
        report(stage, 0L, total, 0L)
        val gate = Semaphore(PARALLEL)
        coroutineScope {
            pending.map { item ->
                async {
                    gate.withPermit {
                        fetchOne(item.url, item.dest, item.sha1, item.size, MAX_FILE_BYTES)
                    }
                    synchronized(lock) {
                        done += item.size
                        val seconds = (System.nanoTime() - start) / 1_000_000_000.0
                        val speed = if (seconds > 0.0) (done / seconds).toLong() else 0L
                        report(stage, done, total, speed)
                    }
                }
            }.awaitAll()
        }
        report(stage, total, total, 0L)
    }

    private suspend fun fetchOne(url: String, dest: File, sha1: String, size: Long, maxBytes: Long) {
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        val limit = if (size in 1..maxBytes) size else maxBytes
        val id = NativeBridge.downloadStart(url, part.absolutePath, sha1, limit, size)
        if (id == 0L) error("Could not start the download (native core unavailable)")
        try {
            while (true) {
                delay(100)
                val status = JSONObject(NativeBridge.downloadStatus(id))
                if (status.has("error")) error(status.getString("error"))
                when (status.getString("state")) {
                    "running" -> Unit
                    "done" -> {
                        if (dest.exists()) dest.delete()
                        if (!part.renameTo(dest)) error("Could not finalize ${dest.name}")
                        return
                    }
                    "cancelled" -> throw CancellationException("Cancelled")
                    else -> error(status.optString("message", "Download failed"))
                }
            }
        } catch (e: CancellationException) {
            NativeBridge.downloadCancel(id)
            throw e
        } finally {
            NativeBridge.downloadForget(id)
        }
    }
}
