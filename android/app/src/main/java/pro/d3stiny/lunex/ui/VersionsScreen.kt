package pro.d3stiny.lunex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pro.d3stiny.lunex.DownloadManager
import pro.d3stiny.lunex.DownloadTask
import pro.d3stiny.lunex.NativeBridge
import pro.d3stiny.lunex.Phase
import pro.d3stiny.lunex.VersionItem
import pro.d3stiny.lunex.VersionList
import pro.d3stiny.lunex.VersionRepository

private val FILTERS = listOf(
    "release" to "Releases",
    "snapshot" to "Snapshots",
    "old_beta" to "Old beta",
    "old_alpha" to "Old alpha",
)

@Composable
fun VersionsScreen() {
    var manifest by remember { mutableStateOf<String?>(null) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf("release") }
    val tasks by DownloadManager.tasks.collectAsState()

    LaunchedEffect(reloadKey) {
        loading = true
        fetchError = null
        VersionRepository.fetchManifestJson()
            .onSuccess { manifest = it }
            .onFailure { fetchError = it.message ?: "Could not download the version list" }
        loading = false
    }

    val parsed: Result<VersionList>? = remember(manifest, kind) {
        manifest?.let { VersionRepository.parseVersionList(NativeBridge.parseVersions(it, kind)) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Minecraft versions",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "Official metadata from Mojang. Downloads fetch and verify the client JAR only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FILTERS.forEach { (value, label) ->
                FilterChip(
                    selected = kind == value,
                    onClick = { kind = value },
                    label = { Text(label) },
                )
            }
        }

        val problem = fetchError ?: parsed?.exceptionOrNull()?.message
        when {
            loading && manifest == null -> CircularProgressIndicator()
            problem != null -> {
                Text(
                    text = problem,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { reloadKey++ }) { Text("Retry") }
            }
            parsed != null -> {
                val list = parsed.getOrNull()
                if (list != null) {
                    Text(
                        text = "Latest release ${list.latestRelease} · latest snapshot ${list.latestSnapshot}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(list.versions, key = { it.id }) { v ->
                            val task = tasks.firstOrNull { it.id == v.id }
                            val downloaded = remember(tasks, v.id) { DownloadManager.isDownloaded(v.id) }
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(v.id, color = MaterialTheme.colorScheme.onSurface)
                                        Text(
                                            text = v.releaseTime.take(10),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    VersionAction(v, task, downloaded)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionAction(item: VersionItem, task: DownloadTask?, downloaded: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            task != null && task.phase.active -> {
                Text(
                    text = task.phase.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { DownloadManager.cancel(item.id) }) { Text("Cancel") }
            }
            downloaded -> {
                Text(
                    text = "Downloaded",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = { DownloadManager.remove(item.id) }) { Text("Remove") }
            }
            task?.phase == Phase.Failed ->
                TextButton(onClick = { DownloadManager.enqueue(item) }) { Text("Retry") }
            else ->
                TextButton(onClick = { DownloadManager.enqueue(item) }) { Text("Download") }
        }
    }
}
