package pro.d3stiny.lunex

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads runtime files over HTTPS and checks their SHA-256 before anything is unpacked. */
object RuntimeDownloader {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_SUMS_BYTES = 64 * 1024
    private const val MAX_FILE_BYTES = 600L * 1024 * 1024

    private fun open(address: String): HttpURLConnection {
        require(address.startsWith("https://")) { "Runtime downloads must use HTTPS" }
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "LunexLauncher")
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            error("The download server answered $code")
        }
        return connection
    }

    /** The published checksums, keyed by file name. */
    fun fetchSums(): Map<String, String> {
        val connection = open(RuntimeSource.url(RuntimeSource.SUMS_FILE))
        try {
            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(MAX_SUMS_BYTES + 1)
                var length = 0
                while (length < buffer.size) {
                    val n = input.read(buffer, length, buffer.size - length)
                    if (n < 0) break
                    length += n
                }
                if (length > MAX_SUMS_BYTES) error("The checksum list is too large")
                buffer.copyOf(length)
            }
            return RuntimeSource.parseSums(String(bytes, Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Downloads [name] into [target] and reports (bytes read, total or -1).
     * Throws, and deletes the file, if the SHA-256 does not match [expectedSha256].
     */
    fun download(
        name: String,
        expectedSha256: String,
        target: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val connection = open(RuntimeSource.url(name))
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val total = connection.contentLengthLong
            if (total > MAX_FILE_BYTES) error("The runtime file is too large")
            var read = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > MAX_FILE_BYTES) error("The runtime file is too large")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        onProgress(read, total)
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                target.delete()
                error("The downloaded file did not match its checksum, so it was discarded")
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }
}
