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
import pro.d3stiny.lunex.TouchButton

private const val BUTTON_DP = 52f
private const val MOVE_DP = 120f
private const val LAYOUT_DP = 280f

@Composable
fun ControlsScreen() {
    var config by remember { mutableStateOf(AppSettings.load().controls) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun persist() {
        AppSettings.save(AppSettings.load().copy(controls = config))
    }

    val selected = config.buttons.firstOrNull { it.id == selectedId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Controls", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Drag a button or the movement control to place it. Tap a button to change what it " +
                "presses or its size. Changes are saved as you make them.",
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

        Text("Movement", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                ControlsConfig.MOVE_JOYSTICK to "Joystick",
                ControlsConfig.MOVE_WASD to "W A S D keys",
                ControlsConfig.MOVE_NONE to "None",
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = config.movement == mode,
                    onClick = {
                        config = config.withMovement(mode)
                        persist()
                    },
                    label = { Text(label) },
                )
            }
        }

        if (selected != null) {
            Text("Button: ${selected.label}", style = MaterialTheme.typography.titleSmall)
            KeyPicker(
                current = selected.key,
                onPick = { key ->
                    config = config.withKey(selected.id, key)
                    persist()
                },
            )
            Text(
                "Size ${"%.1f".format(selected.size)}x",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = selected.size,
                onValueChange = { config = config.withSize(selected.id, it) },
                onValueChangeFinished = { persist() },
                valueRange = 0.5f..2f,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        config = config.removed(selected.id)
                        selectedId = null
                        persist()
                    },
                ) {
                    Text("Remove this button")
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { adding = !adding }) {
                Text(if (adding) "Cancel" else "Add a button")
            }
            Text(
                "${config.buttons.size} of ${ControlsConfig.MAX_BUTTONS}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (adding) {
            Text("Choose what the new button presses:", style = MaterialTheme.typography.bodySmall)
            KeyPicker(
                current = null,
                onPick = { key ->
                    val (next, id) = config.addButton(key)
                    if (id.isNotEmpty()) {
                        config = next
                        selectedId = id
                        persist()
                    }
                    adding = false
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
            "Mouse pointer size ${"%.1f".format(config.cursorScale)}x",
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = config.cursorScale,
            onValueChange = { config = config.copy(cursorScale = it) },
            onValueChangeFinished = { persist() },
            valueRange = 0.5f..3f,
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
        TextButton(
            onClick = {
                val defaults = ControlsConfig()
                config = config.copy(
                    joystickX = defaults.joystickX,
                    joystickY = defaults.joystickY,
                    buttons = defaults.buttons,
                )
                selectedId = null
                persist()
            },
        ) {
            Text("Reset positions and keys")
        }

        Text("Mouse pad test", style = MaterialTheme.typography.titleMedium)
        Text(
            "Drag to move the pointer by the distance your finger moves. Tap to left-click, " +
                "long-press to right-click.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MousePad(sensitivity = config.sensitivity, cursorScale = config.cursorScale)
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
        if (config.movement != ControlsConfig.MOVE_NONE) {
            val label = if (config.movement == ControlsConfig.MOVE_WASD) "WASD" else "Move"
            TouchDot(
                id = ControlsConfig.MOVE_ID,
                label = label,
                x = config.joystickX,
                y = config.joystickY,
                diameter = MOVE_DP * config.buttonScale,
                area = area,
                selected = false,
                onTap = {},
                onDrag = onDrag,
                onDragEnd = onDragEnd,
            )
        }
        config.buttons.forEach { b: TouchButton ->
            TouchDot(
                id = b.id,
                label = b.label,
                x = b.x,
                y = b.y,
                diameter = BUTTON_DP * config.buttonScale * b.size,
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
private fun KeyPicker(current: String?, onPick: (String) -> Unit) {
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
                label = { Text(ControlsConfig.labelFor(key)) },
            )
        }
    }
}

@Composable
private fun MousePad(sensitivity: Float, cursorScale: Float) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursor by remember { mutableStateOf(Offset(120f, 120f)) }
    var leftClicks by remember { mutableIntStateOf(0) }
    var rightClicks by remember { mutableIntStateOf(0) }
    val fill = MaterialTheme.colorScheme.primary

    Text(
        text = "Pointer ${cursor.x.toInt()}, ${cursor.y.toInt()}   " +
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
                    // The pointer moves by the finger's distance, scaled by mouse speed.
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
            drawCursor(cursor, fill, cursorScale)
        }
    }
}

private fun DrawScope.drawCursor(at: Offset, color: Color, scale: Float) {
    val path = Path().apply {
        moveTo(at.x, at.y)
        lineTo(at.x, at.y + 36f * scale)
        lineTo(at.x + 10f * scale, at.y + 27f * scale)
        lineTo(at.x + 26f * scale, at.y + 27f * scale)
        close()
    }
    drawPath(path, Color.White)
    drawPath(path, Color.Black, style = Stroke(width = 2.5f * scale))
}
