package pro.d3stiny.lunex

import java.io.File
import org.json.JSONObject

object AppPaths {
    lateinit var files: File
        private set

    fun init(dir: File) {
        files = dir
    }
}

data class Blocker(val id: String, val message: String)

data class Readiness(val ready: Boolean, val blockers: List<Blocker>)

sealed interface LaunchOutcome {
    data class Blocked(val blockers: List<Blocker>) : LaunchOutcome
    data class Failed(val reason: String) : LaunchOutcome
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
            .put("libraries_ready", versionDir != null && File(versionDir, "libraries/.complete").isFile)
            .put("assets_ready", File(files, "assets/.complete").isFile)
            .put("java_runtime_present", runtime.selected != null)
            .put("graphics_backend_present", File(files, "renderers").list()?.isNotEmpty() == true)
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
            // Say which Java is missing when other versions are installed.
            if (id == "runtime" && entry.versionId != null && runtime.installed.isNotEmpty()) {
                val have = runtime.installed.joinToString { "Java ${it.major}" }
                message = "This version needs Java ${runtime.required}. Installed: $have."
            }
            Blocker(id, message)
        }
        return Readiness(out.getBoolean("ready"), blockers)
    }

    /** The Java major named by the version's JSON, or 0 when it names none. */
    private fun requiredJava(versionDir: File?, versionId: String?): Int {
        if (versionDir == null || versionId == null) return 0
        return runCatching {
            JSONObject(File(versionDir, "$versionId.json").readText())
                .optJSONObject("javaVersion")
                ?.optInt("majorVersion", 0) ?: 0
        }.getOrDefault(0)
    }
}

object Launcher {
    fun tryLaunch(entry: SelectorEntry): LaunchOutcome {
        val readiness = LaunchReadiness.check(entry)
        if (!readiness.ready) return LaunchOutcome.Blocked(readiness.blockers)
        return LaunchOutcome.Failed(
            "The game runner is not implemented in this build, so nothing was started.",
        )
    }
}
