package pro.d3stiny.lunex

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A named game setup. Its game folder is `instances/<id>` in the app's files. */
data class Instance(
    val id: String,
    val name: String,
    val versionId: String,
    val javaMajor: Int?,
    val memoryMb: Int,
    val jvmArgs: List<String>,
)

/**
 * Keeps the instance list in `instances.json`. The Rust core checks every
 * change first, and nothing is saved unless it passes.
 */
object InstanceManager {
    private lateinit var file: File
    private var broken: String? = null
    private val _instances = MutableStateFlow<List<Instance>>(emptyList())
    val instances: StateFlow<List<Instance>> = _instances.asStateFlow()

    fun init(dir: File) {
        file = File(dir, "instances.json")
        if (!file.isFile) return
        try {
            _instances.value = parse(JSONObject(file.readText()).getJSONArray("instances"))
        } catch (e: Exception) {
            broken = "The saved instance list could not be read, so nothing can be changed."
        }
    }

    fun gameDir(id: String): File = File(File(AppPaths.files, "instances"), id)

    /** Each returns an error message, or null when the change was saved. */
    fun create(name: String, versionId: String): String? = apply(
        JSONObject()
            .put("op", "create")
            .put("name", name)
            .put("version_id", versionId)
            .put("java_major", JSONObject.NULL),
    )

    fun rename(id: String, name: String): String? =
        apply(JSONObject().put("op", "rename").put("id", id).put("name", name))

    fun delete(id: String): String? {
        val problem = apply(JSONObject().put("op", "delete").put("id", id))
        if (problem == null) gameDir(id).deleteRecursively()
        return problem
    }

    private fun apply(op: JSONObject): String? {
        broken?.let { return it }
        val current = if (file.isFile) file.readText() else """{"instances":[]}"""
        val out = JSONObject(NativeBridge.applyInstanceOp(current, op.toString()))
        if (out.has("error")) return out.getString("error")
        val store = out.getJSONObject("store")
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(store.toString())
        if (!temp.renameTo(file)) return "Could not save the instance list"
        _instances.value = parse(store.getJSONArray("instances"))
        return null
    }

    private fun parse(array: JSONArray): List<Instance> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        val args = o.getJSONArray("jvm_args")
        Instance(
            id = o.getString("id"),
            name = o.getString("name"),
            versionId = o.getString("version_id"),
            javaMajor = if (o.isNull("java_major")) null else o.getInt("java_major"),
            memoryMb = o.getInt("memory_mb"),
            jvmArgs = List(args.length()) { j -> args.getString(j) },
        )
    }
}
