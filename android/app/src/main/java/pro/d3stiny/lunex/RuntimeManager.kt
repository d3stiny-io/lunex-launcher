package pro.d3stiny.lunex

import android.content.Context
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
)

/** Java runtimes supplied by the user. The Rust core validates all of them. */
object RuntimeManager {
    private const val MAX_ARCHIVE_BYTES = 600L * 1024 * 1024

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RuntimeState())
    val state: StateFlow<RuntimeState> = _state.asStateFlow()

    private val root: File get() = File(AppPaths.files, "runtime")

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
                val result = JSONObject(
                    NativeBridge.importRuntime(copy.absolutePath, root.absolutePath),
                )
                if (result.has("error")) error(result.getString("error"))
                val installed = parse(result.getJSONObject("runtime"))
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
