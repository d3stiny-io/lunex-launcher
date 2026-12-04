package pro.d3stiny.lunex

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import java.io.File
import java.util.zip.ZipFile
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

data class GameState(
    val running: Boolean = false,
    val message: String? = null,
    val log: String = "",
)

/** Decides whether a launch can start, then starts it. */
object Launcher {
    fun tryLaunch(context: Context, entry: SelectorEntry, instance: Instance? = null): LaunchOutcome {
        val readiness = LaunchReadiness.check(entry)
        val settings = AppSettings.load()
        if (readiness.blockers.isNotEmpty()) return LaunchOutcome.Blocked(readiness.blockers)
        val versionId = entry.versionId
            ?: return LaunchOutcome.Failed("Download a Minecraft version first.")
        val required = LaunchReadiness.requiredJava(
            File(File(AppPaths.files, "versions"), versionId),
            versionId,
        )
        val runtime = RuntimeManager.check(required).selected
            ?: return LaunchOutcome.Failed("No Java runtime is installed.")
        GameLauncher.start(context.applicationContext, versionId, runtime, settings, instance)
        return LaunchOutcome.Started
    }
}

/** Builds the launch command and runs the game in the `:game` process. */
object GameLauncher {
    private const val LOG_LINES = 60
    private const val CRASH_LINES = 40
    private const val LOG_REFRESH_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    private var connection: ServiceConnection? = null
    private var logFile: File? = null
    private var exportDir: File? = null
    private var exportGameDir: File? = null
    private var finished = false

    private val refresh = object : Runnable {
        override fun run() {
            if (!_state.value.running) return
            _state.update { it.copy(log = readLog()) }
            thread(name = "lunex-log-export") { exportLogs() }
            main.postDelayed(this, LOG_REFRESH_MS)
        }
    }

    /** Call on the main thread. Does nothing while a game is running. */
    fun start(
        app: Context,
        versionId: String,
        runtime: JavaRuntime,
        settings: AppSettings.Settings,
        instance: Instance? = null,
    ) {
        if (_state.value.running) return
        val log = File(app.filesDir, "game-logs/$versionId.log")
        logFile = log
        // Visible in a file manager at Android/data/pro.d3stiny.lunex/files/logs
        exportDir = app.getExternalFilesDir(null)?.let { File(it, "logs") }
        // An instance plays in its own folder, so its saves and mods stay apart from other setups.
        val gameDir = instance?.let { InstanceManager.gameDir(it.id) }
            ?: File(AppPaths.files, "game/$versionId")
        exportGameDir = gameDir
        finished = false
        _state.value = GameState(running = true, message = "Preparing Minecraft $versionId…")
        val nativeLibs = app.applicationInfo.nativeLibraryDir
        thread(name = "lunex-game-prepare") {
            val prepared = runCatching {
                prepare(app, versionId, settings, log, nativeLibs, gameDir, instance, runtime.major)
            }
            main.post {
                prepared.fold(
                    onSuccess = { command -> bind(app, runtime, log, command) },
                    onFailure = { finish(app, error = it.message ?: "Could not prepare the game.") },
                )
            }
        }
    }

    /** Copies the PojavLauncher GLFW classes out of the APK so the JVM can read them from disk. */
    private fun installGlfwClasses(app: Context, reuse: Boolean): File {
        val out = File(AppPaths.files, "glfw/lwjgl-glfw-classes.jar")
        out.parentFile?.mkdirs()
        val stamp = File(out.parentFile, "stamp")
        val current = appStamp(app)
        if (reuse && out.isFile && stamp.isFile && runCatching { stamp.readText() }.getOrNull() == current) {
            return out
        }
        app.assets.open("glfw/lwjgl-glfw-classes.jar").use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        stamp.writeText(current)
        return out
    }

    /** Changes when the app is updated, so files unpacked by an older build are never reused. */
    private fun appStamp(app: Context): String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString()
    }.getOrDefault("0")

    /**
     * Options that speed the game up. Safe mode turns the JIT off, which is a lot slower but
     * avoids any crash the compiler might cause. Otherwise only the fast compiler runs, which
     * starts quickly and uses little memory on a phone. Every option must exist in Java 8, 17
     * and 21, because the JVM refuses to start on one it does not know.
     */
    private fun speedArgs(settings: AppSettings.Settings, javaMajor: Int): List<String> {
        // The JVM host starts every game with a 16 MB class space and a 32 MB code cache, sized
        // for the tiny test JVM. Minecraft needs far more: a full class space throws
        // "OutOfMemoryError: Compressed class space" when a new screen loads classes, and a full
        // code cache turns the compiler off and drops the game back to the slow interpreter.
        // The last value of an option wins, so these replace the small ones.
        val room = listOf("-XX:CompressedClassSpaceSize=64m")
        if (settings.safeMode) return listOf("-Xint") + room
        val args = mutableListOf("-XX:-UsePerfData")
        args += room
        if (settings.highPerformance) {
            args += "-XX:ReservedCodeCacheSize=96m"
        } else {
            args += "-XX:ReservedCodeCacheSize=64m"
            args += "-XX:TieredStopAtLevel=1"
        }
        if (settings.fastLoad) {
            // Start with part of the heap already committed, so it is not resized while loading.
            args += "-Xms${minOf(settings.memoryMb / 2, 512)}M"
            // Skips the class checks for the game's own classes. Present up to Java 17.
            if (javaMajor <= 17) args += "-XX:-BytecodeVerificationRemote"
        }
        return args
    }

    /** Runs off the main thread. Returns the launch command JSON. */
    private fun prepare(
        app: Context,
        versionId: String,
        settings: AppSettings.Settings,
        log: File,
        nativeLibs: String,
        gameDir: File,
        instance: Instance?,
        javaMajor: Int,
    ): String {
        val root = AppPaths.files
        val versionDir = File(File(root, "versions"), versionId)
        val versionJson = File(versionDir, "$versionId.json").readText()
        gameDir.mkdirs()
        // The game window reads the game's options.txt from here to find the GUI size.
        runCatching { File(root, "game-dir.txt").writeText(gameDir.absolutePath) }
        if (settings.lightGraphics) GameOptions.applyLightGraphics(gameDir)
        val natives = File(File(AppPaths.exec, "natives"), versionId)
        // Unpacked game libraries are kept between launches when Fast load is on.
        val nativesStamp = File(natives, ".lunex-extracted")
        val reuseNatives = settings.fastLoad && nativesStamp.isFile &&
            runCatching { nativesStamp.readText() }.getOrNull() == appStamp(app)
        if (!reuseNatives) {
            natives.deleteRecursively()
            natives.mkdirs()
        }
        val account = AccountManager.state.value.active ?: error("No account selected.")
        val context = JSONObject()
            .put("player_name", account.displayName)
            .put("player_uuid", account.uuid)
            .put("access_token", "0")
            .put("user_type", "legacy")
            .put("game_dir", gameDir.absolutePath)
            .put("assets_dir", File(root, "assets").absolutePath)
            .put("libraries_dir", File(root, "libraries").absolutePath)
            .put("natives_dir", natives.absolutePath)
            .put("client_jar", File(versionDir, "client.jar").absolutePath)
            .put("launcher_name", "Lunex")
            .put("launcher_version", "0.1.0")
            // The PojavLauncher GLFW classes replace the desktop GLFW that Mojang ships.
            .put("prepend_classpath", JSONArray().put(installGlfwClasses(app, settings.fastLoad).absolutePath))
            // libpojavexec.so is packed into the APK, so it lives in the app's native library folder.
            .put("extra_library_dirs", JSONArray().put(nativeLibs))
            .put(
                "extra_jvm_args",
                JSONArray()
                    .put("-Xmx${settings.memoryMb}M")
                    // LWJGL and JNA load their Android builds from the app's own libraries.
                    .put("-Dorg.lwjgl.librarypath=$nativeLibs")
                    .put("-Djna.boot.library.path=$nativeLibs")
                    .put("-Djna.nosys=true")
                    // Renderer, window size and allocator settings for the PojavLauncher bridge.
                    .also { args -> GameBridge.jvmArgs(app).forEach { args.put(it) } }
                    .also { args -> speedArgs(settings, javaMajor).forEach { args.put(it) } }
                    // Options set on the instance come last, so they win.
                    .also { args -> instance?.jvmArgs?.forEach { args.put(it) } },
            )
        val built = JSONObject(NativeBridge.buildLaunch(versionJson, context.toString()))
        if (built.has("error")) error(built.getString("error"))
        // The JVM starts in this folder, so Minecraft's logs/ folder is created inside the game.
        built.put("working_dir", gameDir.absolutePath)

        val libraries = built.optJSONArray("natives") ?: JSONArray()
        if (!reuseNatives) {
            for (i in 0 until libraries.length()) {
                val item = libraries.getJSONObject(i)
                val excluded = item.optJSONArray("exclude") ?: JSONArray()
                NativeExtractor.extract(
                    jar = File(item.getString("path")),
                    into = natives,
                    exclude = List(excluded.length()) { excluded.getString(it) },
                )
            }
            nativesStamp.writeText(appStamp(app))
        }

        log.parentFile?.mkdirs()
        log.delete()
        // Diagnostic: which native files exist, and which jars they came from.
        val report = StringBuilder(
            "lunex: mode ${if (settings.safeMode) "safe (interpreter)" else if (settings.highPerformance) "JIT (C1+C2)" else "JIT (C1)"}, " +
                "light graphics ${settings.lightGraphics}, " +
                "fast load ${settings.fastLoad}, debug ${settings.debugLogging}, " +
                "game dir ${gameDir.absolutePath}\n",
        )
        report.append("lunex: natives dir ${natives.absolutePath}${if (reuseNatives) " (reused)" else ""}\n")
        report.append("lunex: natives files: ${natives.list()?.sorted()?.joinToString(", ") ?: "none"}\n")
        for (i in 0 until libraries.length()) {
            report.append("lunex: extracted from ${libraries.getJSONObject(i).getString("path")}\n")
        }
        // Diagnostic: every classpath entry, so a second LWJGL build on the classpath shows up.
        val classpath = built.optJSONArray("classpath") ?: JSONArray()
        report.append("lunex: classpath has ${classpath.length()} entries\n")
        for (i in 0 until classpath.length()) {
            report.append("lunex: classpath ${classpath.getString(i)}\n")
        }
        // Diagnostic: the native libraries LWJGL can load from the app's folder.
        val lwjglNatives = File(nativeLibs).listFiles()
            ?.filter { it.name.contains("lwjgl") || it.name.contains("jnidispatch") || it.name.contains("pojav") }
            ?.sortedBy { it.name }
            ?: emptyList()
        report.append("lunex: bundled natives: ${lwjglNatives.joinToString(", ") { "${it.name} (${it.length()} bytes)" }}\n")
        report.append("lunex: java.library.path ${natives.absolutePath}:$nativeLibs\n")
        log.writeText(report.toString())
        return built.toString()
    }

    private fun bind(app: Context, runtime: JavaRuntime, log: File, command: String) {
        _state.update { it.copy(message = "Starting Minecraft (Java ${runtime.major})…") }
        main.post(refresh)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val replyHandler = object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (msg.what != GameService.MSG_RESULT) return
                        report(app, msg.data.getString(GameService.KEY_RESULT).orEmpty())
                    }
                }
                val out = Message.obtain(null, GameService.MSG_RUN)
                out.replyTo = Messenger(replyHandler)
                out.data = Bundle().apply {
                    putString(GameService.KEY_LIBJVM, runtime.jvmLib)
                    putString(GameService.KEY_HOME, runtime.dir)
                    putString(GameService.KEY_LOG, log.absolutePath)
                    putString(GameService.KEY_COMMAND, command)
                }
                try {
                    Messenger(binder).send(out)
                } catch (e: Exception) {
                    finish(app, error = "Could not reach the game process: ${e.message}")
                }
            }

            // The process died before it reported back: a crash, not a game error.
            override fun onServiceDisconnected(name: ComponentName) {
                if (finished) return
                val hint = if (AppSettings.load().safeMode) "" else "\nIf it keeps stopping, try Safe mode in Settings."
                finish(app, error = "The game process stopped unexpectedly." + crashNote() + hint)
            }

            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        }
        connection = conn
        val bound = app.bindService(Intent(app, GameService::class.java), conn, Context.BIND_AUTO_CREATE)
        if (!bound) {
            finish(app, error = "Could not start the game process.")
            return
        }
        // The window lives in the game process too; the game waits for its surface.
        app.startActivity(Intent(app, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun report(app: Context, json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull()
        when {
            o == null -> finish(app, error = "Unreadable answer from the game.")
            o.optBoolean("ok") -> finish(app, message = "Minecraft closed.")
            else -> finish(app, error = o.optString("error", "Minecraft failed to start."))
        }
    }

    private fun finish(app: Context, message: String? = null, error: String? = null) {
        if (finished) return
        finished = true
        main.removeCallbacks(refresh)
        connection?.let { runCatching { app.unbindService(it) } }
        connection = null
        _state.value = GameState(running = false, message = error ?: message, log = readLog())
        thread(name = "lunex-log-export") { exportLogs() }
    }

    private fun readLog(): String {
        val file = logFile ?: return ""
        if (!file.isFile) return ""
        return runCatching {
            val lines = file.readLines()
            val tail = lines.takeLast(LOG_LINES)
            // The launcher's own notes sit at the top and would fall off the tail.
            val notes = lines.filter { it.startsWith("lunex:") && it !in tail }.take(20)
            // Minecraft's crash report puts the actual exception near its top, far above the
            // tail. Show that part on its own so the cause is visible.
            val crash = crashHeader(lines).filter { it !in tail }
            val parts = mutableListOf<String>()
            parts += notes
            if (crash.isNotEmpty()) {
                parts += "--- crash report (top) ---"
                parts += crash
                parts += "--- end of the log ---"
            }
            parts += tail
            parts.joinToString("\n")
        }.getOrDefault("")
    }

    /**
     * Copies the logs to the app's public-ish folder, `Android/data/pro.d3stiny.lunex/files/logs`,
     * so they can be opened or shared from a file manager. Best effort.
     */
    private fun exportLogs() {
        runCatching {
            val out = exportDir ?: return
            out.mkdirs()
            val log = logFile
            log?.takeIf { it.isFile }?.copyTo(File(out, "game.log"), overwrite = true)
            log?.parentFile?.let { File(it, "hs_err.log") }?.takeIf { it.isFile }
                ?.copyTo(File(out, "hs_err.log"), overwrite = true)
            val game = exportGameDir ?: return
            File(game, "logs/latest.log").takeIf { it.isFile }
                ?.copyTo(File(out, "minecraft-latest.log"), overwrite = true)
            File(game, "crash-reports").listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
                ?.copyTo(File(out, "crash-report.txt"), overwrite = true)
        }
    }

    /** The first part of a Minecraft crash report: description, exception and top stack frames. */
    private fun crashHeader(lines: List<String>): List<String> {
        val start = lines.indexOfFirst { it.contains("Minecraft Crash Report") }
        if (start < 0) return emptyList()
        val out = mutableListOf<String>()
        for (i in start until minOf(lines.size, start + CRASH_LINES)) {
            val line = lines[i]
            if (i > start && line.contains("-- System Details --")) break
            out += line
        }
        return out
    }

    /** The JVM's own crash report, when it managed to write one. */
    private fun crashNote(): String {
        val dir = logFile?.parentFile ?: return ""
        val file = File(dir, "hs_err.log")
        if (!file.isFile) return " No crash report was written."
        val lines = runCatching { file.readLines().take(12) }.getOrDefault(emptyList())
        return "\n" + lines.joinToString("\n")
    }
}

/** Copies the `.so` files from a native library jar into the natives folder. */
internal object NativeExtractor {
    fun extract(jar: File, into: File, exclude: List<String>) {
        into.mkdirs()
        ZipFile(jar).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (entry.isDirectory || name.startsWith("META-INF/")) continue
                if (exclude.any { name.startsWith(it) }) continue
                // Only the file name, so an entry can never write outside the folder.
                val target = File(into, name.substringAfterLast('/'))
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            }
        }
    }
}
