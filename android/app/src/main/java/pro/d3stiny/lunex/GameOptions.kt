package pro.d3stiny.lunex

import java.io.File

/** Lighter graphics options for a game folder that has never been started. */
object GameOptions {
    /**
     * Writes `options.txt` with options that suit a phone, but only when the game has not made
     * one yet, so choices the player made in Minecraft are never overwritten. Options a version
     * does not know are ignored by Minecraft. Both the old and the new name of the graphics
     * option are written, because 1.16 renamed it.
     */
    fun applyFastDefaults(gameDir: File) {
        val file = File(gameDir, "options.txt")
        if (file.exists()) return
        runCatching {
            gameDir.mkdirs()
            file.writeText(
                listOf(
                    "renderDistance:6",
                    "fancyGraphics:false",
                    "graphicsMode:0",
                    "particles:2",
                    "maxFps:60",
                    "mipmapLevels:0",
                    "entityShadows:false",
                    "enableVsync:false",
                    "bobView:false",
                ).joinToString("\n", postfix = "\n"),
            )
        }
    }
}
