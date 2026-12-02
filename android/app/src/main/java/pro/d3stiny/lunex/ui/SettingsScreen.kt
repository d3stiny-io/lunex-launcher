package pro.d3stiny.lunex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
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
import kotlin.math.roundToInt
import pro.d3stiny.lunex.AppSettings

private const val MEMORY_MIN_MB = 512
private const val MEMORY_MAX_MB = 3072
private const val MEMORY_STEP_MB = 128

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
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Text("Game memory", style = MaterialTheme.typography.titleMedium)
        Text(
            "Java heap for Minecraft. Above 2048 MB Android may close the game.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "${settings.memoryMb} MB",
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = settings.memoryMb.toFloat(),
            onValueChange = { raw ->
                val snapped = ((raw / MEMORY_STEP_MB).roundToInt() * MEMORY_STEP_MB)
                settings = settings.copy(memoryMb = snapped.coerceIn(MEMORY_MIN_MB, MEMORY_MAX_MB))
            },
            onValueChangeFinished = { AppSettings.save(settings) },
            valueRange = MEMORY_MIN_MB.toFloat()..MEMORY_MAX_MB.toFloat(),
            steps = (MEMORY_MAX_MB - MEMORY_MIN_MB) / MEMORY_STEP_MB - 1,
        )

        Text("Game picture", style = MaterialTheme.typography.titleMedium)
        Text(
            "How many lines the game draws. Lower is faster and blurrier. Higher is sharper but slower.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppSettings.GAME_HEIGHTS.forEach { h ->
                FilterChip(
                    selected = settings.gameHeight == h,
                    onClick = { update(settings.copy(gameHeight = h)) },
                    label = { Text("${h}p") },
                )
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
