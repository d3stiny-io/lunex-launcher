package pro.d3stiny.lunex

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EngineCategory(val label: String) {
    OriginalJava("Original Minecraft Java Edition"),
    RustJavaCompatible("Rust-based Java-compatible"),
    CommunityRust("Community Rust"),
}

/**
 * [rustTag] is true when the engine is a fan-made implementation written in
 * Rust, so the UI can show where a Minecraft came from. [status] is the
 * snake_case compatibility status understood by the Rust core.
 */
data class Engine(
    val id: String,
    val name: String,
    val category: EngineCategory,
    val origin: String,
    val rustTag: Boolean,
    val status: String,
    val note: String,
)

object EngineCatalog {
    val originalJava = Engine(
        id = "original-java",
        name = "Minecraft Java Edition",
        category = EngineCategory.OriginalJava,
        origin = "Official · Mojang",
        rustTag = false,
        status = "experimental",
        note = "Runs through the bundled GL4ES renderer. Not yet verified as playable on Android.",
    )

    val horizon = Engine(
        id = "horizon",
        name = "Horizon",
        category = EngineCategory.RustJavaCompatible,
        origin = "Fan-made · Rust · LGPL-3.0",
        rustTag = true,
        status = "desktop_only",
        note = "Upstream has no Android build.",
    )

    val all: List<Engine> = listOf(originalJava, horizon)
}

data class SelectorEntry(
    val engine: Engine,
    val versionId: String?,
    val title: String,
    val subtitle: String,
)

fun buildSelectorEntries(): List<SelectorEntry> {
    val java = EngineCatalog.originalJava
    val downloaded = DownloadManager.downloadedVersions()
    val javaEntries = if (downloaded.isEmpty()) {
        listOf(SelectorEntry(java, null, java.name, "No version downloaded yet"))
    } else {
        downloaded.map { SelectorEntry(java, it, "Minecraft $it", java.origin) }
    }
    val others = EngineCatalog.all
        .filter { it.id != java.id }
        .map { SelectorEntry(it, null, it.name, it.origin) }
    return javaEntries + others
}

data class Selection(val engineId: String?, val versionId: String?)

fun resolveSelection(entries: List<SelectorEntry>, selection: Selection): SelectorEntry? =
    entries.firstOrNull {
        it.engine.id == selection.engineId && it.versionId == selection.versionId
    } ?: entries.firstOrNull()

object SelectionStore {
    private lateinit var prefs: SharedPreferences
    private val _selection = MutableStateFlow(Selection(null, null))
    val selection: StateFlow<Selection> = _selection.asStateFlow()
    private val _instanceId = MutableStateFlow<String?>(null)
    /** The instance picked on the Home screen, or null to play a plain version. */
    val instanceId: StateFlow<String?> = _instanceId.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("lunex", Context.MODE_PRIVATE)
        _selection.value = Selection(
            prefs.getString("selected_engine", null),
            prefs.getString("selected_version", null),
        )
        _instanceId.value = prefs.getString("selected_instance", null)
    }

    fun selectInstance(id: String?) {
        prefs.edit().putString("selected_instance", id).apply()
        _instanceId.value = id
    }

    fun select(entry: SelectorEntry) {
        prefs.edit()
            .putString("selected_engine", entry.engine.id)
            .putString("selected_version", entry.versionId)
            .apply()
        _selection.value = Selection(entry.engine.id, entry.versionId)
    }
}
