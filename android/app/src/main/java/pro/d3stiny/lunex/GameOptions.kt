package pro.d3stiny.lunex

import java.io.File

/** Lighter graphics options for the game, written into its options.txt. */
object GameOptions {
    /** Never higher than these, but a lower value the player chose is kept. */
    private const val MAX_RENDER_DISTANCE = 6
    private const val MAX_FPS = 60

    /** Set to exactly this. Options a Minecraft version does not know are ignored by that version. */
    private val FIXED = linkedMapOf(
        "fancyGraphics" to "false",
        // 1.16 renamed fancyGraphics to graphicsMode (0 is fast).
        "graphicsMode" to "0",
        "particles" to "2",
        "mipmapLevels" to "0",
        "entityShadows" to "false",
        "enableVsync" to "false",
        "bobView" to "false",
        "biomeBlendRadius" to "0",
    )

    /**
     * Applies the light options to `options.txt` before the game starts. Everything else in the
     * file stays as it was, and a shorter view distance or lower FPS cap that the player chose
     * is kept. Creates the file when the game has not made one yet.
     */
    fun applyLightGraphics(gameDir: File) {
        runCatching {
            gameDir.mkdirs()
            val file = File(gameDir, "options.txt")
            val lines = if (file.isFile) file.readLines().toMutableList() else mutableListOf()
            val index = HashMap<String, Int>()
            lines.forEachIndexed { i, line ->
                val key = line.substringBefore(':', "")
                if (key.isNotEmpty() && line.contains(':')) index[key] = i
            }

            fun set(key: String, value: String) {
                val at = index[key]
                if (at == null) {
                    index[key] = lines.size
                    lines += "$key:$value"
                } else {
                    lines[at] = "$key:$value"
                }
            }

            /** Sets a number option, but never raises it above [limit]. */
            fun cap(key: String, limit: Int) {
                val current = index[key]?.let { lines[it].substringAfter(':').trim().toIntOrNull() }
                set(key, minOf(current ?: limit, limit).toString())
            }

            FIXED.forEach { (key, value) -> set(key, value) }
            cap("renderDistance", MAX_RENDER_DISTANCE)
            cap("maxFps", MAX_FPS)
            file.writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }
}
