package pro.d3stiny.lunex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import pro.d3stiny.lunex.AppSettings
import pro.d3stiny.lunex.ControlsConfig

private const val BUTTON_DP = 52f
private const val JOYSTICK_DP = 120f
private const val LAYOUT_DP = 260f

@Composable
fun ControlsScreen() {
    var config by remember { mutableStateOf(AppSettings.load().controls) }
    var selectedId by remember { mutableStateOf<String?>(null) }

    fun persist() {
        AppSettings.save(AppSettings.load().copy(controls = config))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Controls", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Drag a button or the joystick to move it. Tap a button to choose the key it presses. " +
                "Changes are saved as you make them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        LayoutEditor(
            config = config,
            selectedId = selectedId,
            onSelect = { id -> selectedId = if (selectedId == id) null else id },
            onDrag = { id, dx, dy -> config = config.moved(id, dx, dy) },
            onDragEnd = { persist() },
        )

        val selected = config.buttons.firstOrNull { it.id == selectedId }
        if (selected != null) {
            KeyPicker(
                label = selected.label,
                current = selected.key,
                onPick = { key ->
                    config = config.withKey(selected.id, key)
                    persist()
                },
            )
        }

        Text("Settings", style = MaterialTheme.typography.titleMedium)
        Text(
            "Button size ${"%.1f".format(config.buttonScale)}x",
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = config.buttonScale,
            onValueChange = { config = config.copy(buttonScale = it) },
            onValueChangeFinished = { persist() },
            valueRange = 0.7f..1.5f,
        )
        Text(
            "Mouse speed ${"%.1f".format(config.sensitivity)}x",
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = config.sensitivity,
            onValueChange = { config = config.copy(sensitivity = it) },
            onValueChangeFinished = { persist() },
            valueRange = 0.5f..2f,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Show movement joystick", modifier = Modifier.weight(1f))
            Switch(
                checked = config.joystickEnabled,
                onCheckedChange = {
                    config = config.copy(joystickEnabled = it)
                    persist()
                },
            )
        }
        TextButton(
            onClick = {
                val defaults = ControlsConfig()
                config = config.copy(
                    joystickX = defaults.joystickX,
                    joystickY = defaults.joystickY,
                    buttons = defaults.buttons,
                )
                persist()
            },
        ) {
            Text("Reset positions and keys")
        }

        Text("Mouse pad test", style = MaterialTheme.typography.titleMedium)
        Text(
            "Drag to move the cursor, tap to left-click, long-press to right-click. " +
                "Not connected to the game yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MousePad(sensitivity = config.sensitivity)
    }
}

@Composable
private fun LayoutEditor(
    config: ControlsConfig,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onDrag: (String, Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    var area by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(LAYOUT_DP.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { area = it },
    ) {
        if (config.joystickEnabled) {
            TouchDot(
                id = ControlsConfig.JOYSTICK_ID,
                label = "Move",
                x = config.joystickX,
                y = config.joystickY,
                diameter = JOYSTICK_DP * config.buttonScale,
                area = area,
                selected = false,
                onTap = {},
                onDrag = onDrag,
                onDragEnd = onDragEnd,
            )
        }
        config.buttons.forEach { b ->
            TouchDot(
                id = b.id,
                label = b.label,
                x = b.x,
                y = b.y,
                diameter = BUTTON_DP * config.buttonScale,
                area = area,
                selected = b.id == selectedId,
                onTap = { onSelect(b.id) },
                onDrag = onDrag,
                onDragEnd = onDragEnd,
            )
        }
    }
}

@Composable
private fun TouchDot(
    id: String,
    label: String,
    x: Float,
    y: Float,
    diameter: Float,
    area: IntSize,
    selected: Boolean,
    onTap: () -> Unit,
    onDrag: (String, Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val density = LocalDensity.current
    val sizePx = with(density) { diameter.dp.toPx() }
    val background = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val textColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (x * area.width - sizePx / 2f).roundToInt(),
                    (y * area.height - sizePx / 2f).roundToInt(),
                )
            }
            .size(diameter.dp)
            .clip(CircleShape)
            .background(background)
            .pointerInput(id) {
                detectTapGestures(onTap = { onTap() })
            }
            .pointerInput(id, area) {
                detectDragGestures(
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                ) { change, drag ->
                    change.consume()
                    if (area.width > 0 && area.height > 0) {
                        onDrag(id, drag.x / area.width, drag.y / area.height)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = textColor)
    }
}

@Composable
private fun KeyPicker(label: String, current: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$label presses", style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ControlsConfig.KEYS.forEach { key ->
                FilterChip(
                    selected = key == current,
                    onClick = { onPick(key) },
                    label = { Text(key) },
                )
            }
        }
    }
}

@Composable
private fun MousePad(sensitivity: Float) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursor by remember { mutableStateOf(Offset(120f, 120f)) }
    var leftClicks by remember { mutableIntStateOf(0) }
    var rightClicks by remember { mutableIntStateOf(0) }
    val fill = MaterialTheme.colorScheme.primary

    Text(
        text = "Cursor ${cursor.x.toInt()}, ${cursor.y.toInt()}   " +
            "Left clicks $leftClicks   Right clicks $rightClicks",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { leftClicks++ },
                    onLongPress = { rightClicks++ },
                )
            }
            .pointerInput(sensitivity) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    cursor = Offset(
                        (cursor.x + dragAmount.x * sensitivity)
                            .coerceIn(0f, boxSize.width.toFloat()),
                        (cursor.y + dragAmount.y * sensitivity)
                            .coerceIn(0f, boxSize.height.toFloat()),
                    )
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCursor(cursor, fill)
        }
    }
}

private fun DrawScope.drawCursor(at: Offset, color: Color) {
    val path = Path().apply {
        moveTo(at.x, at.y)
        lineTo(at.x, at.y + 36f)
        lineTo(at.x + 10f, at.y + 27f)
        lineTo(at.x + 26f, at.y + 27f)
        close()
    }
    drawPath(path, color)
    drawPath(path, Color.White, style = Stroke(width = 3f))
}
