package pro.d3stiny.lunex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.TextButton
import pro.d3stiny.lunex.AppSettings

private val memoryChoices = listOf(1024, 1536, 2048)

@Composable
fun SettingsScreen() {
    var settings by remember { mutableStateOf(AppSettings.load()) }
    var showGraphics by remember { mutableStateOf(false) }

    fun update(next: AppSettings.Settings) {
        settings = next
        AppSettings.save(next)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Text("Game memory", style = MaterialTheme.typography.titleMedium)
        Text(
            "Java heap for Minecraft. Above 2048 MB Android may close the game.",
            style = MaterialTheme.typography.bodyMedium,
        )
        memoryChoices.forEach { mb ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = settings.memoryMb == mb,
                    onClick = { update(settings.copy(memoryMb = mb)) },
                )
                Text("$mb MB")
            }
        }

        Text("Testing", style = MaterialTheme.typography.titleMedium)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Test launch mode")
                Text(
                    "Starts Minecraft without the unverified-engine and graphics checks, so the log shows how far it gets.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = settings.testMode,
                onCheckedChange = { update(settings.copy(testMode = it)) },
            )
        }

        Text("Graphics", style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { showGraphics = !showGraphics }) {
            Text(if (showGraphics) "Hide graphics check" else "Run graphics check")
        }
        if (showGraphics) {
            Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                GraphicsCheck(onClose = { showGraphics = false })
            }
        }
    }
}
