package pro.d3stiny.lunex

object NativeBridge {
    private val loaded: Boolean = try {
        System.loadLibrary("lunex_native")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    external fun nativeVersion(): String

    @JvmStatic
    external fun nativeStatusLabel(status: String): String

    @JvmStatic
    external fun nativeParseVersions(manifestJson: String, kind: String): String

    fun nativeInfo(): String =
        if (loaded) "Native core: ${nativeVersion()}" else "Native core: not loaded"

    /** Rust parses and filters the manifest; errors come back as {"error": ...}. */
    fun parseVersions(manifestJson: String, kind: String): String =
        if (loaded) {
            nativeParseVersions(manifestJson, kind)
        } else {
            """{"error":"Native core is not loaded"}"""
        }
}
