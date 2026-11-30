package pro.d3stiny.lunex

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

enum class Phase(val label: String, val active: Boolean) {
    Queued("Queued", true),
    Metadata("Preparing", true),
    Downloading("Downloading", true),
    Verifying("Verifying", true),
    Done("Done", false),
    Failed("Failed", false),
    Cancelled("Cancelled", false),
}

data class DownloadTask(
    val item: VersionItem,
    val phase: Phase = Phase.Queued,
    val bytes: Long = 0,
    val total: Long = 0,
    val bytesPerSec: Long = 0,
    val message: String? = null,
    val stage: String = "",
) {
    val id: String get() = item.id
}

/**
 * Downloads a version's metadata and client JAR, one at a time. Every file is
 * hash-checked by the Rust core before it is kept. Tasks live in memory only.
 */
object DownloadManager {
    private const val MAX_JSON_BYTES = 4L * 1024 * 1024
    private const val MAX_JAR_BYTES = 512L * 1024 * 1024

    private lateinit var root: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(1)
    private val jobs = HashMap<String, Job>()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun init(filesDir: File) {
        root = File(filesDir, "versions")
    }

    fun isDownloaded(id: String): Boolean = File(File(root, id), "ready").isFile

    fun downloadedVersions(): List<String> =
        root.listFiles()
            ?.filter { File(it, "ready").isFile }
            ?.map { it.name }
            ?.sortedDescending()
            ?: emptyList()

    fun enqueue(item: VersionItem) {
        if (jobs[item.id]?.isActive == true) return
        _tasks.update { list -> list.filter { it.id != item.id } + DownloadTask(item) }
        jobs[item.id] = scope.launch {
            try {
                gate.withPermit { run(item) }
            } catch (e: CancellationException) {
                setTask(item.id) { it.copy(phase = Phase.Cancelled, bytesPerSec = 0) }
                throw e
            } catch (e: Exception) {
                setTask(item.id) {
                    it.copy(
                        phase = Phase.Failed,
                        bytesPerSec = 0,
                        message = e.message ?: "Download failed",
                    )
                }
            }
        }
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
    }

    fun remove(id: String) {
        jobs[id]?.cancel()
        File(root, id).deleteRecursively()
        _tasks.update { list -> list.filter { it.id != id } }
    }

    private fun setTask(id: String, change: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private suspend fun run(item: VersionItem) {
        val dir = File(root, item.id).apply { mkdirs() }
        setTask(item.id) { it.copy(phase = Phase.Metadata, message = null) }

        val jsonFile = File(dir, "${item.id}.json")
        fetch(item.url, jsonFile, MAX_JSON_BYTES, 0L, item.sha1) { _, _, _ -> }

        val client = parseClient(jsonFile.readText(), item.id)
        setTask(item.id) { it.copy(phase = Phase.Downloading, bytes = 0, total = client.size) }

        val part = File(dir, "client.jar.part")
        fetch(client.url, part, MAX_JAR_BYTES, client.size, client.sha1) { bytes, total, speed ->
            setTask(item.id) { it.copy(bytes = bytes, total = total, bytesPerSec = speed) }
        }

        val jar = File(dir, "client.jar")
        if (jar.exists()) jar.delete()
        if (!part.renameTo(jar)) error("Could not finalize the downloaded file")
        val gameRoot = root.parentFile ?: root
        GameFiles.download(jsonFile, gameRoot) { stage, bytes, total, speed ->
            setTask(item.id) {
                it.copy(
                    phase = Phase.Downloading,
                    stage = stage,
                    bytes = bytes,
                    total = total,
                    bytesPerSec = speed,
                )
            }
        }
        // Written only after every library and asset has downloaded and checked out.
        File(dir, "libraries.complete").writeText("ok")
        File(gameRoot, "assets").mkdirs()
        File(gameRoot, "assets/.complete").writeText("ok")
        File(dir, "ready").writeText("ok")
        setTask(item.id) { it.copy(phase = Phase.Done, stage = "", bytes = it.total, message = null) }
    }

    private data class ClientInfo(val url: String, val sha1: String, val size: Long)

    private fun parseClient(detailsJson: String, id: String): ClientInfo {
        val o = JSONObject(NativeBridge.parseClientDownload(detailsJson, id))
        if (o.has("error")) error(o.getString("error"))
        return ClientInfo(o.getString("url"), o.getString("sha1"), o.getLong("size"))
    }

    private fun verifyOrDelete(file: File, sha1: String) {
        val o = JSONObject(NativeBridge.verifySha1(file.absolutePath, sha1))
        if (o.has("error")) {
            file.delete()
            error(o.getString("error"))
        }
    }

    /** Rust downloads and hash-checks the file; this only polls its progress. */
    private suspend fun fetch(
        url: String,
        dest: File,
        maxBytes: Long,
        expectedTotal: Long,
        sha1: String?,
        onProgress: (Long, Long, Long) -> Unit,
    ) {
        val id = NativeBridge.downloadStart(url, dest.absolutePath, sha1 ?: "", maxBytes, expectedTotal)
        if (id == 0L) error("Could not start the download (native core unavailable)")
        try {
            while (true) {
                delay(250)
                val status = JSONObject(NativeBridge.downloadStatus(id))
                if (status.has("error")) error(status.getString("error"))
                onProgress(
                    status.getLong("bytes"),
                    status.getLong("total"),
                    status.getLong("bytes_per_sec"),
                )
                when (status.getString("state")) {
                    "running" -> Unit
                    "done" -> return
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
