package pro.d3stiny.lunex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.unit.dp
import pro.d3stiny.lunex.DownloadManager
import pro.d3stiny.lunex.Instance
import pro.d3stiny.lunex.InstanceManager

@Composable
fun InstancesScreen() {
    val instances by InstanceManager.instances.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Instance?>(null) }
    var deleting by remember { mutableStateOf<Instance?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Instances",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                problem = null
                creating = true
            }) {
                Text("New instance")
            }
        }
        Text(
            text = "An instance is a game setup with its own folder for saves and mods. " +
                "Pick an instance on the Home screen to play it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        problem?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (instances.isEmpty()) {
            Text(
                text = "No instances yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(instances, key = { it.id }) { instance ->
                    InstanceCard(
                        instance = instance,
                        onRename = {
                            problem = null
                            renaming = instance
                        },
                        onDelete = {
                            problem = null
                            deleting = instance
                        },
                    )
                }
            }
        }
    }

    if (creating) {
        CreateDialog(
            onDismiss = { creating = false },
            onCreate = { name, version ->
                val result = InstanceManager.create(name, version)
                problem = result
                result
            },
        )
    }
    renaming?.let { target ->
        RenameDialog(
            current = target,
            onDismiss = { renaming = null },
            onRename = { name ->
                val result = InstanceManager.rename(target.id, name)
                problem = result
                result
            },
        )
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${target.name}?") },
            text = {
                Text("Its game folder, including saves and mods, will be deleted. This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    problem = InstanceManager.delete(target.id)
                    deleting = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun InstanceCard(instance: Instance, onRename: () -> Unit, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = instance.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Minecraft ${instance.versionId} · ${instance.memoryMb} MB · " +
                    "Java: ${instance.javaMajor?.toString() ?: "automatic"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRename) { Text("Rename") }
                TextButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}

@Composable
internal fun CreateDialog(onDismiss: () -> Unit, onCreate: (String, String) -> String?) {
    val versions = remember { DownloadManager.downloadedVersions() }
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(versions.firstOrNull() ?: "") }
    var problem by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New instance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                if (versions.isEmpty()) {
                    Text(
                        text = "Download a Minecraft version first (Versions tab).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "Version",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    versions.forEach { v ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { version = v },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = version == v, onClick = { version = v })
                            Text(v)
                        }
                    }
                }
                problem?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = versions.isNotEmpty(),
                onClick = {
                    val result = onCreate(name, version)
                    problem = result
                    if (result == null) onDismiss()
                },
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun RenameDialog(
    current: Instance,
    onDismiss: () -> Unit,
    onRename: (String) -> String?,
) {
    var name by remember { mutableStateOf(current.name) }
    var problem by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename instance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                problem?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val result = onRename(name)
                problem = result
                if (result == null) onDismiss()
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
