package pro.d3stiny.lunex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pro.d3stiny.lunex.Account
import pro.d3stiny.lunex.AccountManager
import pro.d3stiny.lunex.DownloadManager
import pro.d3stiny.lunex.DownloadTask
import pro.d3stiny.lunex.Engine
import pro.d3stiny.lunex.EngineCatalog
import pro.d3stiny.lunex.GameLauncher
import pro.d3stiny.lunex.GameState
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

@Composable
fun HomeScreen() {
    val tasks by DownloadManager.tasks.collectAsState()
    val selection by SelectionStore.selection.collectAsState()
    val accounts by AccountManager.state.collectAsState()
    val runtimes by RuntimeManager.state.collectAsState()
    val game by GameLauncher.state.collectAsState()
    val context = LocalContext.current
    var showAccounts by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<LaunchOutcome?>(null) }

    val entries = remember(tasks) { buildSelectorEntries() }
    val selected = remember(entries, selection) { resolveSelection(entries, selection) }
    val readiness = remember(selected, tasks, accounts, runtimes) {
        selected?.let { LaunchReadiness.check(it) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(active = accounts.active, onProfile = { showAccounts = true })
        HomeBody(tasks = tasks, modifier = Modifier.weight(1f))
        if (game.running || game.message != null) GameStatusCard(game)
        LaunchBar(
            entries = entries,
            selected = selected,
            readiness = readiness,
            onSelect = { SelectionStore.select(it) },
            onLaunch = { outcome = selected?.let { Launcher.tryLaunch(context, it) } },
        )
    }

    if (showAccounts) {
        AccountsDialog(state = accounts, onDismiss = { showAccounts = false })
    }
    outcome?.let { OutcomeDialog(it, onDismiss = { outcome = null }) }
}

@Composable
private fun TopBar(active: Account?, onProfile: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "dev"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LunexLogo(Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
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
        Spacer(Modifier.weight(1f))
        ProfileChip(active, onProfile)
    }
}

@Composable
private fun ProfileChip(active: Account?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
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
            Column {
                Text(
                    text = active?.displayName ?: "Add account",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (active != null) active.type.label else "No account",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Accounts")
        }
    }
}

@Composable
private fun HomeBody(tasks: List<DownloadTask>, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "An open-source, Rust-powered launcher for Minecraft Java Edition on Android. " +
                "Pre-alpha: games cannot be launched yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EngineCard(Modifier.weight(1f), EngineCatalog.originalJava)
            EngineCard(Modifier.weight(1f), EngineCatalog.horizon)
            InfoCard(
                modifier = Modifier.weight(1f),
                title = "Community Rust implementations",
                origin = "Fan-made · Rust · manifest based",
                status = "Extensible",
                note = "No providers installed. Manifests are validated before anything is installed.",
            )
        }
        RuntimeCard()
        ActivityCard(tasks)
        Text(
            text = remember { NativeBridge.nativeInfo() },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EngineCard(modifier: Modifier, engine: Engine) {
    InfoCard(
        modifier = modifier,
        title = engine.name,
        origin = engine.origin,
        status = NativeBridge.statusLabel(engine.status),
        note = engine.note,
        rust = engine.rustTag,
    )
}

@Composable
private fun InfoCard(
    modifier: Modifier,
    title: String,
    origin: String,
    status: String,
    note: String,
    rust: Boolean = true,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (rust) RustTag()
            }
            Text(
                text = origin,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = status.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
private fun LaunchBar(
    entries: List<SelectorEntry>,
    selected: SelectorEntry?,
    readiness: Readiness?,
    onSelect: (SelectorEntry) -> Unit,
    onLaunch: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1f)) {
                VersionSelector(entries, selected, onSelect)
            }
            LaunchButton(ready = readiness?.ready == true, onClick = onLaunch)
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
private fun LaunchButton(ready: Boolean, onClick: () -> Unit) {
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
            .height(56.dp)
            .widthIn(min = 160.dp),
        shape = RoundedCornerShape(12.dp),
        colors = colors,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("LAUNCH", fontWeight = FontWeight.Bold)
            if (!ready) {
                Text("Not ready", style = MaterialTheme.typography.labelSmall)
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
