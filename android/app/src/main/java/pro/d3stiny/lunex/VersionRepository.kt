package pro.d3stiny.lunex

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class VersionItem(
    val id: String,
    val type: String,
    val releaseTime: String,
    val url: String,
    val sha1: String?,
)

data class VersionList(
    val latestRelease: String,
    val latestSnapshot: String,
    val versions: List<VersionItem>,
)

object VersionRepository {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private const val MAX_BYTES = 8 * 1024 * 1024

    /** Downloads Mojang's real version manifest. Never returns fake data. */
    suspend fun fetchManifestJson(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(MANIFEST_URL).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("User-Agent", "LunexLauncher/0.1")
                val code = conn.responseCode
                if (code != 200) error("Mojang returned HTTP $code")
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size > MAX_BYTES) error("Version manifest is unexpectedly large")
                String(bytes, Charsets.UTF_8)
            } finally {
                conn.disconnect()
            }
        }
    }

    fun parseVersionList(json: String): Result<VersionList> = runCatching {
        val root = JSONObject(json)
        if (root.has("error")) error(root.getString("error"))
        val arr = root.getJSONArray("versions")
        VersionList(
            latestRelease = root.getString("latest_release"),
            latestSnapshot = root.getString("latest_snapshot"),
            versions = List(arr.length()) { i ->
                val v = arr.getJSONObject(i)
                VersionItem(
                    id = v.getString("id"),
                    type = v.getString("type"),
                    releaseTime = v.getString("release_time"),
                    url = v.getString("url"),
                    sha1 = if (v.isNull("sha1")) null else v.getString("sha1"),
                )
            },
        )
    }
}
