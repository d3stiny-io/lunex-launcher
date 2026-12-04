package pro.d3stiny.lunex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.roundToInt
import pro.d3stiny.lunex.Account
import pro.d3stiny.lunex.AccountManager
import pro.d3stiny.lunex.AppPaths
import pro.d3stiny.lunex.AppSettings
import pro.d3stiny.lunex.DownloadManager
import pro.d3stiny.lunex.DownloadTask
import pro.d3stiny.lunex.Engine
import pro.d3stiny.lunex.EngineCatalog
import pro.d3stiny.lunex.GameLauncher
import pro.d3stiny.lunex.GameState
import pro.d3stiny.lunex.Instance
import pro.d3stiny.lunex.InstanceManager
import pro.d3stiny.lunex.LaunchOutcome
import pro.d3stiny.lunex.LaunchReadiness
import pro.d3stiny.lunex.Launcher
import pro.d3stiny.lunex.NativeBridge
import pro.d3stiny.lunex.Phase
import pro.d3stiny.lunex.Readiness
import pro.d3stiny.lunex.RuntimeManager
import pro.d3stiny.lunex.SelectionStore
import pro.d3stiny.lunex.SelectorEntry
import pro.d3stiny.lunex.buildSelectorEntries
import pro.d3stiny.lunex.resolveSelection

private val ReadyGreen = Color(0xFF4CD08A)
private val WarnAmber = Color(0xFFF2B35B)

/** What Java the selected version needs, and which installed major version will run it. */
private data class JavaInfo(val required: Int, val found: Int?)

private fun javaInfo(entry: SelectorEntry?): JavaInfo? {
    val id = entry?.versionId ?: return null
    val dir = File(File(AppPaths.files, "versions"), id)
    val required = LaunchReadiness.requiredJava(dir, id)
    return JavaInfo(required, RuntimeManager.check(required).selected?.major)
}

/**
 * The landscape home screen. Left: what you are about to play. Right: details and shortcuts.
 * [onOpen] jumps to another tab.
 */
@Composable
internal fun HomeScreen(onOpen: (Tab) -> Unit = {}) {
    val tasks by DownloadManager.tasks.collectAsState()
    val selection by SelectionStore.selection.collectAsState()
    val accounts by AccountManager.state.collectAsState()
    val runtimes by RuntimeManager.state.collectAsState()
    val game by GameLauncher.state.collectAsState()
    val context = LocalContext.current
    var showAccounts by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<LaunchOutcome?>(null) }
    var creatingInstance by remember { mutableStateOf(false) }
    val instances by InstanceManager.instances.collectAsState()
    val activeInstanceId by SelectionStore.instanceId.collectAsState()

    val entries = remember(tasks) { buildSelectorEntries() }
    val selected = remember(entries, selection) { resolveSelection(entries, selection) }
    val downloadedIds = remember(tasks) { DownloadManager.downloadedVersions().toSet() }
    // The instance only counts while its version is the selected one.
    val activeInstance = remember(instances, activeInstanceId, selected) {
        instances.firstOrNull { it.id == activeInstanceId && it.versionId == selected?.versionId }
    }

    fun pickInstance(instance: Instance) {
        if (instance.versionId !in downloadedIds) {
            onOpen(Tab.Versions)
            return
        }
        entries.firstOrNull {
            it.engine.id == EngineCatalog.originalJava.id && it.versionId == instance.versionId
        }?.let { SelectionStore.select(it) }
        SelectionStore.selectInstance(instance.id)
    }
    val readiness = remember(selected, tasks, accounts, runtimes) {
        selected?.let { LaunchReadiness.check(it) }
    }
    val java = remember(selected, runtimes) { javaInfo(selected) }
    val settings = remember(game.running) { AppSettings.load() }
    val downloaded = remember(tasks) { DownloadManager.downloadedVersions().size }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HomeHeader()
            PlayCard(
                entries = entries,
                selected = selected,
                readiness = readiness,
                java = java,
                memoryMb = settings.memoryMb,
                onSelect = {
                    SelectionStore.select(it)
                    SelectionStore.selectInstance(null)
                },
                onLaunch = {
                    outcome = selected?.let { Launcher.tryLaunch(context, it, activeInstance) }
                },
            )
            InstanceStrip(
                instances = instances,
                downloaded = downloadedIds,
                activeId = activeInstance?.id,
                onPick = { pickInstance(it) },
                onNew = { creatingInstance = true },
                onManage = { onOpen(Tab.Instances) },
            )
            AccountCard(active = accounts.active, onClick = { showAccounts = true })
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (game.running || game.message != null) GameStatusCard(game)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(Modifier.weight(1f), "Version", selected?.versionId ?: "None")
                StatTile(
                    Modifier.weight(1f),
                    "Java",
                    when {
                        java == null -> "None"
                        java.found != null -> "Java ${java.found}"
                        else -> "Missing"
                    },
                )
                StatTile(Modifier.weight(1f), "Memory", "${settings.memoryMb} MB")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(
                    Modifier.weight(1f),
                    "Versions",
                    "$downloaded downloaded",
                    Icons.Filled.Menu,
                ) { onOpen(Tab.Versions) }
                ActionTile(
                    Modifier.weight(1f),
                    "Controls",
                    "Mouse ${(settings.controls.sensitivity * 100).roundToInt()}%",
                    Icons.Filled.Settings,
                ) { onOpen(Tab.Controls) }
                ActionTile(
                    Modifier.weight(1f),
                    "Settings",
                    "Memory and size",
                    Icons.Filled.Build,
                ) { onOpen(Tab.Settings) }
            }
            RuntimeCard()
            ActivityCard(tasks)
            EnginesCard()
            Text(
                text = remember { NativeBridge.nativeInfo() },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showAccounts) {
        AccountsDialog(state = accounts, onDismiss = { showAccounts = false })
    }
    if (creatingInstance) {
        CreateDialog(
            onDismiss = { creatingInstance = false },
            onCreate = { name, version ->
                val before = InstanceManager.instances.value.map { it.id }.toSet()
                val problem = InstanceManager.create(name, version)
                if (problem == null) {
                    // Switch to the instance that was just made.
                    InstanceManager.instances.value.firstOrNull { it.id !in before }
                        ?.let { pickInstance(it) }
                }
                problem
            },
        )
    }
    outcome?.let { OutcomeDialog(it, onDismiss = { outcome = null }) }
}

/** A row of instance cards under the Play card, for switching setup in one tap. */
@Composable
private fun InstanceStrip(
    instances: List<Instance>,
    downloaded: Set<String>,
    activeId: String?,
    onPick: (Instance) -> Unit,
    onNew: () -> Unit,
    onManage: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Instances",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onManage) { Text("Manage") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            instances.forEach { instance ->
                val here = instance.versionId in downloaded
                val active = instance.id == activeId
                Surface(
                    onClick = { onPick(instance) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 120.dp, max = 200.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = instance.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (active) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (here) instance.versionId else "${instance.versionId} · not downloaded",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Surface(
                onClick = onNew,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Box(
                    modifier = Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+ New",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (instances.isEmpty()) {
            Text(
                text = "No instances yet. An instance keeps its own saves and mods for one Minecraft version.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeHeader() {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "dev"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RailMark(Modifier.size(32.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = "Lunex Launcher",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "v$version · pre-alpha",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlayCard(
    entries: List<SelectorEntry>,
    selected: SelectorEntry?,
    readiness: Readiness?,
    java: JavaInfo?,
    memoryMb: Int,
    onSelect: (SelectorEntry) -> Unit,
    onLaunch: () -> Unit,
) {
    val ready = readiness?.ready == true
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF222B5A), Color(0xFF161C38))),
                RoundedCornerShape(24.dp),
            )
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BlockIcon(Modifier.size(60.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Minecraft",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = selected?.engine?.name ?: "No engine",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (selected?.engine?.rustTag == true) RustTag()
                    }
                }
                PlayButton(ready = ready, onClick = onLaunch)
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(if (java == null) "Java" else "Java ${java.required}")
                Chip("$memoryMb MB")
                Chip("64-bit")
                Chip("GL4ES")
            }
            VersionSelector(entries, selected, onSelect)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (ready) ReadyGreen else WarnAmber),
                )
                Text(
                    text = if (ready) "Ready" else "Not ready",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (ready) {
                        selected?.subtitle ?: ""
                    } else {
                        readiness?.blockers?.firstOrNull()?.message?.lineSequence()?.first()
                            ?: "Pick a version"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PlayButton(ready: Boolean, onClick: () -> Unit) {
    val colors = if (ready) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Button(
        onClick = onClick,
        modifier = Modifier
            .height(52.dp)
            .widthIn(min = 112.dp),
        shape = CircleShape,
        colors = colors,
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("Play", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** A plain grass block: a green top over dirt, with no texture. */
@Composable
private fun BlockIcon(modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(12.dp))) {
        val grass = size.height * 0.36f
        drawRect(Color(0xFF8A5A2E))
        drawRect(Color(0xFF5FAE3D), size = Size(size.width, grass))
    }
}

@Composable
private fun AccountCard(active: Account?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = active?.displayName?.firstOrNull()?.uppercase() ?: "?",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = active?.displayName ?: "Add an account",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (active != null) active.type.label else "No account yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (active != null) "Switch" else "Add",
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun StatTile(modifier: Modifier, label: String, value: String) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionTile(
    modifier: Modifier,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EnginesCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Engines",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            EngineLine(EngineCatalog.originalJava)
            EngineLine(EngineCatalog.horizon)
        }
    }
}

@Composable
private fun EngineLine(engine: Engine) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = engine.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (engine.rustTag) RustTag()
        Text(
            text = NativeBridge.statusLabel(engine.status).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ActivityCard(tasks: List<DownloadTask>) {
    val lines = tasks.takeLast(3).reversed().map { t ->
        when (t.phase) {
            Phase.Done -> "Downloaded Minecraft ${t.id}"
            Phase.Failed -> "Download of ${t.id} failed"
            Phase.Cancelled -> "Cancelled ${t.id}"
            else -> "${t.phase.label} ${t.id}"
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Recent activity (this session)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (lines.isEmpty()) {
                Text(
                    text = "Nothing yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            lines.forEach {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun VersionSelector(
    entries: List<SelectorEntry>,
    selected: SelectorEntry?,
    onSelect: (SelectorEntry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = selected?.title ?: "Nothing to launch",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (selected?.engine?.rustTag == true) RustTag()
                    }
                    Text(
                        text = selected?.subtitle ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose version")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { entry ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(entry.title)
                                if (entry.engine.rustTag) RustTag()
                            }
                            Text(
                                text = entry.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(entry)
                    },
                )
            }
        }
    }
}

@Composable
private fun OutcomeDialog(outcome: LaunchOutcome, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        title = {
            Text(
                when (outcome) {
                    is LaunchOutcome.Blocked -> "Can't launch yet"
                    is LaunchOutcome.Failed -> "Launch failed"
                    LaunchOutcome.Started -> "Starting Minecraft"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (outcome) {
                    is LaunchOutcome.Blocked -> {
                        Text("Resolve these first:")
                        outcome.blockers.forEach { Text("• ${it.message}") }
                    }
                    is LaunchOutcome.Failed -> Text(outcome.reason)
                    LaunchOutcome.Started -> Text("Progress shows on the Home screen.")
                }
            }
        },
    )
}

@Composable
private fun GameStatusCard(game: GameState) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = game.message ?: "Minecraft is running…",
                style = MaterialTheme.typography.titleSmall,
            )
            if (game.log.isNotEmpty()) {
                Text(
                    text = game.log,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}
