package pro.d3stiny.lunex

/**
 * Where Lunex downloads its Java runtimes from. The files are built and
 * uploaded by `.github/workflows/runtime-build.yml`.
 */
object RuntimeSource {
    /** Public HTTPS address of the runtime proxy (tools/runtime-proxy), without a trailing slash. */
    const val BASE_URL = "https://api.lunex.cc.cd/download/runtime"

    const val SUMS_FILE = "SHA256SUMS.txt"

    /** Java majors offered, with the file name each one has in the bucket. */
    val files: Map<Int, String> = mapOf(
        8 to "java8.tar.xz",
        17 to "java17.tar.xz",
        21 to "java21.tar.xz",
    )

    val configured: Boolean get() = BASE_URL.startsWith("https://")

    fun url(name: String): String = "$BASE_URL/$name"

    /**
     * Reads `sha256sum` output, one `<64 hex digits>  <file name>` per line.
     * Names that are not runtime files are ignored.
     */
    fun parseSums(text: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (line in text.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size != 2) continue
            val hash = parts[0].lowercase()
            val name = parts[1].removePrefix("*").trim()
            val isHex = hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }
            if (isHex && name in files.values) out[name] = hash
        }
        return out
    }
}
