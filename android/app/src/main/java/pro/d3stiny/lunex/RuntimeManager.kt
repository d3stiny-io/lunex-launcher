package pro.d3stiny.lunex

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

data class JavaRuntime(
    val dir: String,
    val version: String,
    val major: Int,
    val jvmLib: String = "",
)

data class RuntimeCheck(
    val installed: List<JavaRuntime>,
    val problems: List<String>,
    val required: Int,
    val selected: JavaRuntime?,
)

data class RuntimeState(
    val installed: List<JavaRuntime> = emptyList(),
    val problems: List<String> = emptyList(),
    val importing: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    /** 0..1 while a download has a known size, otherwise null. */
    val progress: Float? = null,
)

/** Java runtimes: downloaded by Lunex or imported by the user. The Rust core validates all of them. */
object RuntimeManager {
    private const val MAX_ARCHIVE_BYTES = 600L * 1024 * 1024
    private const val AUTO_TRIED = "auto_install_tried"

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RuntimeState())
    val state: StateFlow<RuntimeState> = _state.asStateFlow()

    private val root: File get() = File(AppPaths.exec, "runtime")

    fun init(context: Context) {
        app = context.applicationContext
        refresh()
    }

    /** Pass 0 when the version does not name a Java major. */
    fun check(requiredMajor: Int): RuntimeCheck {
        val o = JSONObject(NativeBridge.checkRuntime(root.absolutePath, requiredMajor))
        if (o.has("error")) {
            return RuntimeCheck(emptyList(), listOf(o.getString("error")), requiredMajor, null)
        }
        val runtimes = o.getJSONArray("runtimes")
        val problems = o.getJSONArray("problems")
        return RuntimeCheck(
            installed = List(runtimes.length()) { parse(runtimes.getJSONObject(it)) },
            problems = List(problems.length()) {
                val p = problems.getJSONObject(it)
                "${File(p.getString("dir")).name}: ${p.getString("error")}"
            },
            required = o.getInt("required"),
            selected = o.optJSONObject("selected")?.let { parse(it) },
        )
    }

    private fun parse(o: JSONObject) =
        JavaRuntime(
            o.getString("dir"),
            o.getString("version"),
            o.getInt("major"),
            o.optString("jvm_lib"),
        )

    private fun refresh() {
        val found = check(0)
        _state.update { it.copy(installed = found.installed, problems = found.problems) }
    }

    /** Runs in its own scope, so leaving the screen does not stop it. */
    @Synchronized
    fun importArchive(uri: Uri) {
        if (_state.value.importing) return
        _state.update { it.copy(importing = true, message = "Copying the archive…", error = null) }
        scope.launch {
            val copy = File(app.cacheDir, "runtime-import.archive")
            try {
                val input = app.contentResolver.openInputStream(uri)
                    ?: error("Could not open the selected file")
                input.use { source -> copy.outputStream().use { copyCapped(source, it) } }
                _state.update { it.copy(message = "Unpacking and checking…") }
                val installed = unpack(copy)
                _state.update { it.copy(message = "Imported Java ${installed.version}.") }
            } catch (e: Exception) {
                _state.update { it.copy(message = null, error = e.message ?: "Import failed") }
            } finally {
                copy.delete()
                refresh()
                _state.update { it.copy(importing = false) }
            }
        }
    }

    /** The Rust core unpacks the archive and checks that it holds a usable Java. */
    private fun unpack(archive: File): JavaRuntime {
        val result = JSONObject(NativeBridge.importRuntime(archive.absolutePath, root.absolutePath))
        if (result.has("error")) error(result.getString("error"))
        return parse(result.getJSONObject("runtime"))
    }

    /** Downloads the Java versions that are not installed yet. */
    @Synchronized
    fun installFromServer() {
        if (_state.value.importing) return
        if (!RuntimeSource.configured) {
            _state.update { it.copy(error = "Java download is not set up in this build.") }
            return
        }
        _state.update {
            it.copy(importing = true, message = "Checking what to download…", error = null, progress = null)
        }
        scope.launch {
            try {
                val have = check(0).installed.map { it.major }.toSet()
                val missing = RuntimeSource.files.filterKeys { it !in have }
                if (missing.isEmpty()) {
                    _state.update { it.copy(message = "Java is already installed.") }
                    return@launch
                }
                val sums = RuntimeDownloader.fetchSums()
                var step = 0
                val skipped = mutableListOf<Int>()
                for ((major, name) in missing) {
                    step++
                    val expected = sums[name]
                    if (expected == null) {
                        // One runtime that is not published yet must not block the others.
                        skipped += major
                        continue
                    }
                    val copy = File(app.cacheDir, "runtime-download.archive")
                    try {
                        var lastPercent = -1
                        RuntimeDownloader.download(name, expected, copy) { read, total ->
                            val percent = if (total > 0) (read * 100 / total).toInt() else -1
                            if (percent != lastPercent) {
                                lastPercent = percent
                                _state.update {
                                    it.copy(
                                        message = "Downloading Java $major ($step of ${missing.size})…",
                                        progress = if (percent >= 0) percent / 100f else null,
                                    )
                                }
                            }
                        }
                        _state.update { it.copy(message = "Unpacking Java $major…", progress = null) }
                        unpack(copy)
                    } finally {
                        copy.delete()
                    }
                }
                if (skipped.size == missing.size) {
                    error("No checksum was published for Java ${skipped.joinToString()}")
                }
                _state.update {
                    it.copy(
                        message = if (skipped.isEmpty()) {
                            "Java is ready."
                        } else {
                            "Java is ready, except Java ${skipped.joinToString()} (not published yet)."
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = null, error = e.message ?: "Download failed") }
            } finally {
                refresh()
                _state.update { it.copy(importing = false, progress = null) }
            }
        }
    }

    /**
     * First launch only: if no Java is installed and the network is unmetered
     * (Wi-Fi), download it. Otherwise the person taps Download Java.
     */
    fun autoInstallIfMissing() {
        if (!RuntimeSource.configured) return
        if (_state.value.installed.isNotEmpty()) return
        val prefs = app.getSharedPreferences("lunex_runtime", Context.MODE_PRIVATE)
        if (prefs.getBoolean(AUTO_TRIED, false)) return
        if (!onUnmeteredNetwork()) return
        prefs.edit().putBoolean(AUTO_TRIED, true).apply()
        installFromServer()
    }

    private fun onUnmeteredNetwork(): Boolean {
        val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    @Synchronized
    fun remove(runtime: JavaRuntime) {
        if (_state.value.importing) return
        File(runtime.dir).deleteRecursively()
        _state.update { it.copy(message = null, error = null) }
        refresh()
    }

    private fun copyCapped(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            total += n
            if (total > MAX_ARCHIVE_BYTES) error("The selected file is too large")
            output.write(buffer, 0, n)
        }
    }
}
