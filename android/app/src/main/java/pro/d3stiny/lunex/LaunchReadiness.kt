package pro.d3stiny.lunex

import android.content.Context
import java.io.File
import org.json.JSONObject

object AppPaths {
    /**
     * Game data: settings, controls, accounts, instances, downloads and game folders.
     * It lives in Android/data/pro.d3stiny.lunex/files, so it can be seen in a file manager.
     */
    lateinit var files: File
        private set

    /**
     * The Java runtime and Minecraft's extracted natives. They stay in the private app folder,
     * because Android does not load or run native code from external storage.
     */
    lateinit var exec: File
        private set

    /** The native libraries bundled in the APK, such as the GL4ES graphics backend. */
    lateinit var nativeLibs: File
        private set

    fun init(context: Context) {
        nativeLibs = File(context.applicationInfo.nativeLibraryDir)
        exec = context.filesDir
        files = context.getExternalFilesDir(null) ?: context.filesDir
    }

    /** Copies the small settings files from the old private folder the first time. */
    fun migrateSettings(context: Context) {
        for (name in listOf("settings.json", "accounts.json", "instances.json")) {
            val from = File(context.filesDir, name)
            val to = File(files, name)
            if (from.isFile && !to.exists()) runCatching { from.copyTo(to) }
        }
    }
}

data class Blocker(val id: String, val message: String)

data class Readiness(val ready: Boolean, val blockers: List<Blocker>)

sealed interface LaunchOutcome {
    data class Blocked(val blockers: List<Blocker>) : LaunchOutcome
    data class Failed(val reason: String) : LaunchOutcome
    data object Started : LaunchOutcome
}

object LaunchReadiness {
    /** Looks at the real files on disk, then lets the Rust core decide. */
    fun check(entry: SelectorEntry): Readiness {
        val files = AppPaths.files
        val versionDir = entry.versionId?.let { File(File(files, "versions"), it) }
        val required = requiredJava(versionDir, entry.versionId)
        val runtime = RuntimeManager.check(required)
        val req = JSONObject()
            .put("engine_status", entry.engine.status)
            .put(
                "client_jar_verified",
                entry.versionId != null && DownloadManager.isDownloaded(entry.versionId),
            )
            .put("libraries_ready", versionDir != null && File(versionDir, "libraries.complete").isFile)
            .put("assets_ready", File(files, "assets/.complete").isFile)
            .put("java_runtime_present", runtime.selected != null)
            .put(
                "graphics_backend_present",
                File(AppPaths.nativeLibs, "libgl4es_114.so").isFile ||
                    File(files, "renderers").list()?.isNotEmpty() == true,
            )
            .put("account_signed_in", AccountManager.state.value.active != null)

        val out = JSONObject(NativeBridge.checkLaunch(req.toString()))
        if (out.has("error")) {
            return Readiness(false, listOf(Blocker("error", out.getString("error"))))
        }
        val arr = out.getJSONArray("blockers")
        val blockers = List(arr.length()) { i ->
            val b = arr.getJSONObject(i)
            val id = b.getString("id")
            var message = b.getString("message")
            // Name the exact marker file checked, so a stale install is easy to spot.
            diagnosticPath(id, files, versionDir)?.let { path ->
                val state = if (File(path).isFile) "found" else "missing"
                message = "$message\nChecked: $path ($state)"
            }
            // Say which Java is missing when other versions are installed.
            if (id == "runtime" && entry.versionId != null && runtime.installed.isNotEmpty()) {
                val have = runtime.installed.joinToString { "Java ${it.major}" }
                message = "This version needs Java ${runtime.required}. Installed: $have."
            }
            Blocker(id, message)
        }
        val all = if (usesLwjgl2(versionDir, entry.versionId)) {
            blockers + Blocker(
                "lwjgl2",
                "This version uses LWJGL 2 (Minecraft 1.12.2 and older), which Lunex cannot run yet. " +
                    "Versions 1.13 and newer work with it.",
            )
        } else {
            blockers
        }
        return Readiness(out.getBoolean("ready") && all.size == blockers.size, all)
    }

    /** True when the version's libraries include LWJGL 2, which Minecraft 1.12.2 and older use. */
    internal fun usesLwjgl2(versionDir: File?, versionId: String?): Boolean {
        if (versionDir == null || versionId == null) return false
        return runCatching {
            val libs = JSONObject(File(versionDir, "$versionId.json").readText())
                .optJSONArray("libraries") ?: return false
            (0 until libs.length()).any {
                val name = libs.getJSONObject(it).optString("name")
                name.startsWith("org.lwjgl.lwjgl:lwjgl:") || name.startsWith("org.lwjgl.lwjgl:lwjgl-platform:")
            }
        }.getOrDefault(false)
    }

    /** The marker file a blocker looks at, or null when it has none. */
    private fun diagnosticPath(id: String, files: File, versionDir: File?): String? =
        when (id) {
            "client" -> versionDir?.let { File(it, "ready").path }
            "libraries" -> versionDir?.let { File(it, "libraries.complete").path }
            "assets" -> File(files, "assets/.complete").path
            else -> null
        }

    /** The Java major named by the version's JSON, or 0 when it names none. */
    internal fun requiredJava(versionDir: File?, versionId: String?): Int {
        if (versionDir == null || versionId == null) return 0
        return runCatching {
            JSONObject(File(versionDir, "$versionId.json").readText())
                .optJSONObject("javaVersion")
                ?.optInt("majorVersion", 0) ?: 0
        }.getOrDefault(0)
    }
}
