package pro.d3stiny.lunex

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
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

    fun isDownloaded(id: String): Boolean = File(File(root, id), "client.jar").isFile

    fun downloadedVersions(): List<String> =
        root.listFiles()
            ?.filter { File(it, "client.jar").isFile }
            ?.map { it.name }
            ?.sortedDescending()
            ?: emptyList()

    fun downloadedVersions(): List<String> =
        root.listFiles()
            ?.filter { File(it, "client.jar").isFile }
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
        fetch(item.url, jsonFile, MAX_JSON_BYTES, 0L) { _, _, _ -> }
        if (item.sha1 != null) verifyOrDelete(jsonFile, item.sha1)

        val client = parseClient(jsonFile.readText(), item.id)
        setTask(item.id) { it.copy(phase = Phase.Downloading, bytes = 0, total = client.size) }

        val part = File(dir, "client.jar.part")
        fetch(client.url, part, MAX_JAR_BYTES, client.size) { bytes, total, speed ->
            setTask(item.id) { it.copy(bytes = bytes, total = total, bytesPerSec = speed) }
        }

        setTask(item.id) { it.copy(phase = Phase.Verifying, bytesPerSec = 0) }
        verifyOrDelete(part, client.sha1)

        val jar = File(dir, "client.jar")
        if (jar.exists()) jar.delete()
        if (!part.renameTo(jar)) error("Could not finalize the downloaded file")
        setTask(item.id) { it.copy(phase = Phase.Done, bytes = it.total, message = null) }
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

    private suspend fun fetch(
        url: String,
        dest: File,
        maxBytes: Long,
        expectedTotal: Long,
        onProgress: (Long, Long, Long) -> Unit,
    ) {
        require(url.startsWith("https://")) { "Refusing to download over an insecure connection" }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "LunexLauncher/0.1")
            val code = conn.responseCode
            if (code != 200) error("Server returned HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedTotal
            if (total > maxBytes) error("File is larger than the allowed limit")

            var done = 0L
            var windowStart = System.nanoTime()
            var windowBytes = 0L
            val buf = ByteArray(64 * 1024)
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        windowBytes += n
                        if (done > maxBytes) error("File exceeded the allowed size")
                        val elapsed = System.nanoTime() - windowStart
                        if (elapsed >= 500_000_000L) {
                            onProgress(done, total, windowBytes * 1_000_000_000L / elapsed)
                            windowStart = System.nanoTime()
                            windowBytes = 0
                        }
                    }
                }
            }
            onProgress(done, total, 0)
        } catch (e: Throwable) {
            dest.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}
