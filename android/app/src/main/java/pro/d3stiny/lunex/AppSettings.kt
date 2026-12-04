package pro.d3stiny.lunex

import java.io.File
import org.json.JSONObject

/** Launcher settings, saved as settings.json in the app's files folder. */
object AppSettings {
    data class Settings(
        /** Java heap for the game, in megabytes. */
        val memoryMb: Int = 1024,
        /** On-screen touch controls: layout, key presses and sensitivity. */
        val controls: ControlsConfig = ControlsConfig(),
        /** Tallest the game draws, in pixels. The game is scaled up to the screen. One of [GAME_HEIGHTS]. */
        val gameHeight: Int = 480,
        /**
         * Fast load: skips Java's class checks, reuses unpacked game libraries between launches
         * and gives a new game folder lighter graphics options on its first start.
         */
        val fastLoad: Boolean = true,
        /**
         * Lighter graphics options (shorter view distance, fast graphics, fewer particles, 60 FPS
         * cap) written into the game's options.txt before every launch.
         */
        val lightGraphics: Boolean = true,
        /** Lets Java's second compiler (C2) run too. Faster once warmed up, heavier at first. */
        val highPerformance: Boolean = false,
        /** Runs Java with the JIT turned off. Very slow, but a fallback if the game crashes. */
        val safeMode: Boolean = false,
        /** Verbose LWJGL and GL4ES logging. Useful for bug reports, but slows the game down. */
        val debugLogging: Boolean = false,
    )

    /** Game heights offered in Settings. */
    val GAME_HEIGHTS: List<Int> = listOf(360, 480, 540, 720)

    private const val FILE = "settings.json"

    fun load(): Settings = runCatching {
        val o = JSONObject(File(AppPaths.files, FILE).readText())
        Settings(
            memoryMb = o.optInt("memoryMb", 1024),
            controls = ControlsConfig.fromJson(o.optJSONObject("controls")),
            gameHeight = o.optInt("gameHeight", 480).takeIf { it in GAME_HEIGHTS } ?: 480,
            fastLoad = o.optBoolean("fastLoad", true),
            lightGraphics = o.optBoolean("lightGraphics", true),
            highPerformance = o.optBoolean("highPerformance", false),
            safeMode = o.optBoolean("safeMode", false),
            debugLogging = o.optBoolean("debugLogging", false),
        )
    }.getOrDefault(Settings())

    fun save(settings: Settings) {
        runCatching {
            val o = JSONObject()
                .put("memoryMb", settings.memoryMb)
                .put("controls", settings.controls.toJson())
                .put("gameHeight", settings.gameHeight)
                .put("fastLoad", settings.fastLoad)
                .put("lightGraphics", settings.lightGraphics)
                .put("highPerformance", settings.highPerformance)
                .put("safeMode", settings.safeMode)
                .put("debugLogging", settings.debugLogging)
            File(AppPaths.files, FILE).writeText(o.toString())
        }
    }
}
