package pro.d3stiny.lunex

object NativeBridge {
    private val loaded: Boolean = try {
        System.loadLibrary("lunex_native")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    private const val NOT_LOADED = """{"error":"Native core is not loaded"}"""

    @JvmStatic
    external fun nativeVersion(): String

    @JvmStatic
    external fun nativeStatusLabel(status: String): String

    @JvmStatic
    external fun nativeParseVersions(manifestJson: String, kind: String): String

    @JvmStatic
    external fun nativeVerifySha1(path: String, expected: String): String

    @JvmStatic
    external fun nativeParseClientDownload(detailsJson: String, id: String): String

    @JvmStatic
    external fun nativeCheckLaunch(requirementsJson: String): String

    fun checkLaunch(requirementsJson: String): String =
        if (loaded) nativeCheckLaunch(requirementsJson) else NOT_LOADED

    fun statusLabel(status: String): String =
        if (loaded) nativeStatusLabel(status) else status

    @JvmStatic
    external fun nativeCheckLaunch(requirementsJson: String): String

    fun checkLaunch(requirementsJson: String): String =
        if (loaded) nativeCheckLaunch(requirementsJson) else NOT_LOADED

    fun statusLabel(status: String): String =
        if (loaded) nativeStatusLabel(status) else status

    fun nativeInfo(): String =
        if (loaded) "Native core: ${nativeVersion()}" else "Native core: not loaded"

    /** All of these return JSON; failures come back as {"error": ...}. */
    fun parseVersions(manifestJson: String, kind: String): String =
        if (loaded) nativeParseVersions(manifestJson, kind) else NOT_LOADED

    fun verifySha1(path: String, expected: String): String =
        if (loaded) nativeVerifySha1(path, expected) else NOT_LOADED

    fun parseClientDownload(detailsJson: String, id: String): String =
        if (loaded) nativeParseClientDownload(detailsJson, id) else NOT_LOADED
}
