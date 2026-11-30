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

    @JvmStatic
    external fun nativeDownloadStart(
        url: String,
        dest: String,
        sha1: String,
        maxBytes: Long,
        expectedTotal: Long,
    ): Long

    @JvmStatic
    external fun nativeDownloadStatus(id: Long): String

    @JvmStatic
    external fun nativeDownloadCancel(id: Long)

    @JvmStatic
    external fun nativeDownloadForget(id: Long)

    @JvmStatic
    external fun nativeResolveVersion(versionJson: String): String

    @JvmStatic
    external fun nativeParseAssetIndex(indexJson: String): String

    fun resolveVersion(versionJson: String): String =
        if (loaded) nativeResolveVersion(versionJson) else NOT_LOADED

    fun parseAssetIndex(indexJson: String): String =
        if (loaded) nativeParseAssetIndex(indexJson) else NOT_LOADED

    @JvmStatic
    external fun nativeLocalAccount(name: String): String

    @JvmStatic
    external fun nativeBuildLaunch(versionJson: String, contextJson: String): String

    fun localAccount(name: String): String =
        if (loaded) nativeLocalAccount(name) else NOT_LOADED

    fun buildLaunch(versionJson: String, contextJson: String): String =
        if (loaded) nativeBuildLaunch(versionJson, contextJson) else NOT_LOADED

    @JvmStatic
    external fun nativeCheckRuntime(root: String, requiredMajor: Int): String

    @JvmStatic
    external fun nativeImportRuntime(archivePath: String, root: String): String

    fun checkRuntime(root: String, requiredMajor: Int): String =
        if (loaded) nativeCheckRuntime(root, requiredMajor) else NOT_LOADED

    /** Blocks while unpacking: call it off the main thread. */
    fun importRuntime(archivePath: String, root: String): String =
        if (loaded) nativeImportRuntime(archivePath, root) else NOT_LOADED

    @JvmStatic
    external fun nativeApplyInstanceOp(store: String, op: String): String

    /** `store` is the saved list. Returns {"store": ...} or {"error": ...}. */
    fun applyInstanceOp(store: String, op: String): String =
        if (loaded) nativeApplyInstanceOp(store, op) else NOT_LOADED

    @JvmStatic
    external fun nativeJavaVersion(libjvm: String, javaHome: String, logDir: String): String

    /**
     * Starts a JVM and reads its version. A JVM crash kills the calling
     * process, so only call this from the separate `:jvm` process.
     */
    fun javaVersion(libjvm: String, javaHome: String, logDir: String): String =
        if (loaded) nativeJavaVersion(libjvm, javaHome, logDir) else NOT_LOADED

    @JvmStatic
    external fun nativeRunGame(libjvm: String, javaHome: String, logFile: String, command: String): String

    /**
     * Runs the game until it exits and returns {"ok": true} or {"error": ...}.
     * Blocks, so call it only from the separate `:game` process.
     */
    fun runGame(libjvm: String, javaHome: String, logFile: String, command: String): String =
        if (loaded) nativeRunGame(libjvm, javaHome, logFile, command) else NOT_LOADED

    fun nativeInfo(): String =
        if (loaded) "Native core: ${nativeVersion()}" else "Native core: not loaded"

    fun statusLabel(status: String): String =
        if (loaded) nativeStatusLabel(status) else status

    /** All of these return JSON; failures come back as {"error": ...}. */
    fun parseVersions(manifestJson: String, kind: String): String =
        if (loaded) nativeParseVersions(manifestJson, kind) else NOT_LOADED

    fun verifySha1(path: String, expected: String): String =
        if (loaded) nativeVerifySha1(path, expected) else NOT_LOADED

    fun parseClientDownload(detailsJson: String, id: String): String =
        if (loaded) nativeParseClientDownload(detailsJson, id) else NOT_LOADED

    fun checkLaunch(requirementsJson: String): String =
        if (loaded) nativeCheckLaunch(requirementsJson) else NOT_LOADED

    /** Returns a job id, or 0 when the download could not be started. */
    fun downloadStart(
        url: String,
        dest: String,
        sha1: String,
        maxBytes: Long,
        expectedTotal: Long,
    ): Long =
        if (loaded) nativeDownloadStart(url, dest, sha1, maxBytes, expectedTotal) else 0L

    fun downloadStatus(id: Long): String =
        if (loaded) nativeDownloadStatus(id) else NOT_LOADED

    fun downloadCancel(id: Long) {
        if (loaded) nativeDownloadCancel(id)
    }

    fun downloadForget(id: Long) {
        if (loaded) nativeDownloadForget(id)
    }
}
