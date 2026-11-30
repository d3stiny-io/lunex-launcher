package pro.d3stiny.lunex

import java.io.File
import org.json.JSONObject

/** Launcher settings, saved as settings.json in the app's files folder. */
object AppSettings {
    data class Settings(
        /** Java heap for the game, in megabytes. */
        val memoryMb: Int = 1024,
        /** Lets the game start before the graphics layer and engine check are done. */
        val testMode: Boolean = true,
        /** On-screen touch controls: layout, key presses and sensitivity. */
        val controls: ControlsConfig = ControlsConfig(),
    )

    private const val FILE = "settings.json"

    fun load(): Settings = runCatching {
        val o = JSONObject(File(AppPaths.files, FILE).readText())
        Settings(
            memoryMb = o.optInt("memoryMb", 1024),
            testMode = o.optBoolean("testMode", true),
            controls = ControlsConfig.fromJson(o.optJSONObject("controls")),
        )
    }.getOrDefault(Settings())

    fun save(settings: Settings) {
        runCatching {
            val o = JSONObject()
                .put("memoryMb", settings.memoryMb)
                .put("testMode", settings.testMode)
                .put("controls", settings.controls.toJson())
            File(AppPaths.files, FILE).writeText(o.toString())
        }
    }
}
