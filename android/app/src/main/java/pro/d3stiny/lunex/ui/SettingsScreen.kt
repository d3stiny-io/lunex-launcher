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

private enum class Category(val label: String) {
    Video("Video"),
    Java("Java"),
    Launcher("Launcher"),
}

@Composable
fun SettingsScreen() {
    var settings by remember { mutableStateOf(AppSettings.load()) }
    var showGraphics by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf(Category.Video) }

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

        // The same groups the other launchers use. Controls have their own tab.
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Category.values().forEach { c ->
                FilterChip(
                    selected = category == c,
                    onClick = { category = c },
                    label = { Text(c.label) },
                )
            }
        }

        when (category) {
            Category.Video -> {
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
                SettingToggle(
                    title = "Light graphics",
                    detail = "Before each launch, sets fast graphics, fewer particles, no vsync, a view " +
                        "distance of at most 6 and a 60 FPS cap in the game's options. " +
                        "Turn it off to keep your own Minecraft video settings.",
                    checked = settings.lightGraphics,
                    onChange = { update(settings.copy(lightGraphics = it)) },
                )
                Text("Graphics check", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showGraphics = !showGraphics }) {
                    Text(if (showGraphics) "Hide graphics check" else "Run graphics check")
                }
                if (showGraphics) {
                    Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                        GraphicsCheck(onClose = { showGraphics = false })
                    }
                }
            }

            Category.Java -> {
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
                SettingToggle(
                    title = "Fast load",
                    detail = "Skips Java's class checks and keeps the game's unpacked libraries between " +
                        "launches, so the game starts sooner.",
                    checked = settings.fastLoad,
                    onChange = { update(settings.copy(fastLoad = it)) },
                )
                SettingToggle(
                    title = "High performance Java",
                    detail = "Also runs Java's second compiler. The game gets faster after a minute or " +
                        "two of playing, but starts heavier and warms the phone more. If the game stops " +
                        "unexpectedly, turn this off.",
                    checked = settings.highPerformance,
                    onChange = { update(settings.copy(highPerformance = it)) },
                )
                SettingToggle(
                    title = "Safe mode",
                    detail = "Turns Java's compiler off. The game becomes much slower, but this can help " +
                        "if it stops unexpectedly. Leave it off for normal play.",
                    checked = settings.safeMode,
                    onChange = { update(settings.copy(safeMode = it)) },
                )
            }

            Category.Launcher -> {
                SettingToggle(
                    title = "Debug logging",
                    detail = "Adds detailed graphics and library messages to game.log. Turn it on for a " +
                        "bug report, and off again after, because it slows the game down.",
                    checked = settings.debugLogging,
                    onChange = { update(settings.copy(debugLogging = it)) },
                )
                Text("Logs", style = MaterialTheme.typography.titleMedium)
                Text(
                    "game.log, native.log, minecraft-latest.log and crash-report.txt are saved in " +
                        "Android/data/pro.d3stiny.lunex/files/logs.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun SettingToggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
