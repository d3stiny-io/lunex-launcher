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

    fun nativeInfo(): String =
        if (loaded) "Native core: ${nativeVersion()}" else "Native core: not loaded"
}
