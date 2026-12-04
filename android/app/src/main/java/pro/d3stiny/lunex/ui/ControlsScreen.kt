package pro.d3stiny.lunex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import pro.d3stiny.lunex.AppSettings
import pro.d3stiny.lunex.ControlsConfig
import pro.d3stiny.lunex.TouchButton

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
            "This is the game screen. Drag a control to move it, tap a button to change it. " +
                "Changes are saved as you make them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        GameLayoutEditor(
            config = config,
            selectedId = selectedId,
            onSelect = { id -> selectedId = if (selectedId == id) null else id },
            onDrag = { id, dx, dy -> config = config.moved(id, dx, dy) },
            onDragEnd = { persist() },
        )

        Text("Movement", style = MaterialTheme.typography.titleMedium)
        ChoiceRow(
            options = listOf(
                ControlsConfig.MOVE_JOYSTICK to "Joystick",
                ControlsConfig.MOVE_WASD to "W A S D keys",
                ControlsConfig.MOVE_NONE to "None",
            ),
            current = config.movement,
        ) {
            config = config.withMovement(it)
            persist()
        }

        if (selected != null) {
            Text("Button: ${selected.label}", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = selected.label,
                onValueChange = {
                    config = config.withLabel(selected.id, it)
                    persist()
                },
                label = { Text("Text on the button (up to ${ControlsConfig.MAX_LABEL} letters)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("What it presses:", style = MaterialTheme.typography.bodySmall)
            KeyPicker(
                current = selected.key,
                onPick = { key ->
                    config = config.withKey(selected.id, key)
                    persist()
                },
            )
            LabeledSlider(
                text = "Size of this button ${"%.1f".format(selected.size)}x",
                value = selected.size,
                min = 0.5f,
                max = 2f,
                onChange = { config = config.withSize(selected.id, it) },
                onFinish = { persist() },
            )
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

        SectionTitle("Buttons")
        LabeledSlider(
            text = "Button size ${"%.1f".format(config.buttonScale)}x",
            value = config.buttonScale,
            min = 0.7f,
            max = 1.5f,
            onChange = { config = config.copy(buttonScale = it) },
            onFinish = { persist() },
        )
        LabeledSlider(
            text = "See-through ${(config.buttonOpacity * 100).roundToInt()}%",
            value = config.buttonOpacity,
            min = 0.2f,
            max = 1f,
            onChange = { config = config.copy(buttonOpacity = it) },
            onFinish = { persist() },
        )
        Text("Colour", style = MaterialTheme.typography.bodyMedium)
        ChoiceRow(
            options = listOf(
                ControlsConfig.THEME_DARK to "Dark",
                ControlsConfig.THEME_BLUE to "Blue",
                ControlsConfig.THEME_LIGHT to "Light",
            ),
            current = config.buttonTheme,
        ) {
            config = config.copy(buttonTheme = it)
            persist()
        }

        SectionTitle("Joystick")
        LabeledSlider(
            text = "Joystick size ${"%.1f".format(config.joystickScale)}x",
            value = config.joystickScale,
            min = 0.6f,
            max = 1.6f,
            onChange = { config = config.copy(joystickScale = it) },
            onFinish = { persist() },
        )
        LabeledSlider(
            text = "Dead zone ${(config.deadZone * 100).roundToInt()}%",
            value = config.deadZone,
            min = 0.05f,
            max = 0.6f,
            onChange = { config = config.copy(deadZone = it) },
            onFinish = { persist() },
        )

        SectionTitle("Mouse")
        LabeledSlider(
            text = "Mouse speed ${"%.1f".format(config.sensitivity)}x",
            value = config.sensitivity,
            min = 0.5f,
            max = 2f,
            onChange = { config = config.copy(sensitivity = it) },
            onFinish = { persist() },
        )
        LabeledSlider(
            text = "Pointer size ${"%.1f".format(config.cursorScale)}x",
            value = config.cursorScale,
            min = 0.5f,
            max = 3f,
            onChange = { config = config.copy(cursorScale = it) },
            onFinish = { persist() },
        )
        Text("Pointer colour", style = MaterialTheme.typography.bodyMedium)
        ChoiceRow(
            options = listOf(
                ControlsConfig.FILL_WHITE to "White",
                ControlsConfig.FILL_YELLOW to "Yellow",
                ControlsConfig.FILL_CYAN to "Cyan",
            ),
            current = config.cursorFill,
        ) {
            config = config.copy(cursorFill = it)
            persist()
        }
        Text("Pointer outline", style = MaterialTheme.typography.bodyMedium)
        ChoiceRow(
            options = listOf(
                ControlsConfig.OUTLINE_BLACK to "Black",
                ControlsConfig.OUTLINE_WHITE to "White",
                ControlsConfig.OUTLINE_NONE to "None",
            ),
            current = config.cursorOutline,
        ) {
            config = config.copy(cursorOutline = it)
            persist()
        }
        LabeledSlider(
            text = "Hold time for mining ${config.longPressMs} ms",
            value = config.longPressMs.toFloat(),
            min = 150f,
            max = 800f,
            onChange = { config = config.copy(longPressMs = it.roundToInt()) },
            onFinish = { persist() },
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Invert vertical look", modifier = Modifier.weight(1f))
            Switch(
                checked = config.invertLook,
                onCheckedChange = {
                    config = config.copy(invertLook = it)
                    persist()
                },
            )
        }
        ToggleRow("Tap to click in the world", config.tapToClick) {
            config = config.copy(tapToClick = it)
            persist()
        }
        ToggleRow("Tap the hotbar to pick a slot", config.hotbarTap) {
            config = config.copy(hotbarTap = it)
            persist()
        }
        ToggleRow("Vibrate when a button is pressed", config.hapticFeedback) {
            config = config.copy(hapticFeedback = it)
            persist()
        }
        ToggleRow("Sprint when the joystick is pushed fully forward", config.joystickSprint) {
            config = config.copy(joystickSprint = it)
            persist()
        }

        TextButton(
            onClick = {
                config = ControlsConfig()
                selectedId = null
                persist()
            },
        ) {
            Text("Reset everything to the default layout")
        }

        Text("Pointer test", style = MaterialTheme.typography.titleMedium)
        Text(
            "Drag to move the pointer by the distance your finger moves. Tap to left-click, " +
                "long-press to right-click.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PointerTest(config)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun LabeledSlider(
    text: String,
    value: Float,
    min: Float,
    max: Float,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onFinish,
        valueRange = min..max,
    )
}

@Composable
private fun ChoiceRow(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = current == value,
                onClick = { onPick(value) },
                label = { Text(label) },
            )
        }
    }
}

/**
 * The same screen the game draws, scaled to fit. The sizes are in dp, the same as the game uses,
 * so the buttons look the same. Drag a control to move it; tap a button to select it.
 */
@Composable
private fun GameLayoutEditor(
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
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black)
            .onSizeChanged { area = it },
    ) {
        if (config.movement == ControlsConfig.MOVE_JOYSTICK) {
            val d = ControlsConfig.JOYSTICK_DP * config.buttonScale * config.joystickScale
            PlacedControl(
                id = ControlsConfig.MOVE_ID,
                x = config.joystickX,
                y = config.joystickY,
                area = area,
                sizeDp = d,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                onTap = {},
            ) { size ->
                GameMoveCircle(size, config.buttonTheme, config.buttonOpacity)
            }
        } else if (config.movement == ControlsConfig.MOVE_WASD) {
            val key = ControlsConfig.BUTTON_DP * config.buttonScale
            val step = key * ControlsConfig.WASD_STEP
            listOf("W" to (0f to -1f), "A" to (-1f to 0f), "S" to (0f to 1f), "D" to (1f to 0f))
                .forEach { (label, dir) ->
                    PlacedControl(
                        id = ControlsConfig.MOVE_ID,
                        x = config.joystickX,
                        y = config.joystickY,
                        offsetDp = Offset(dir.first * step, dir.second * step),
                        area = area,
                        sizeDp = key,
                        onDrag = onDrag,
                        onDragEnd = onDragEnd,
                        onTap = {},
                    ) { size ->
                        GameKey(label, size, config.buttonTheme, config.buttonOpacity, selected = false)
                    }
                }
        }
        config.buttons.forEach { b: TouchButton ->
            PlacedControl(
                id = b.id,
                x = b.x,
                y = b.y,
                area = area,
                sizeDp = ControlsConfig.BUTTON_DP * config.buttonScale * b.size,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                onTap = { onSelect(b.id) },
            ) { size ->
                GameKey(b.label, size, config.buttonTheme, config.buttonOpacity, selected = b.id == selectedId)
            }
        }
    }
}

@Composable
private fun PlacedControl(
    id: String,
    x: Float,
    y: Float,
    area: IntSize,
    sizeDp: Float,
    offsetDp: Offset = Offset.Zero,
    onDrag: (String, Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onTap: () -> Unit,
    content: @Composable (androidx.compose.ui.unit.Dp) -> Unit,
) {
    val density = LocalDensity.current
    val sizePx = with(density) { sizeDp.dp.toPx() }
    val offPx = with(density) { Offset(offsetDp.x.dp.toPx(), offsetDp.y.dp.toPx()) }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (x * area.width - sizePx / 2f + offPx.x).roundToInt(),
                    (y * area.height - sizePx / 2f + offPx.y).roundToInt(),
                )
            }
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
    ) {
        content(sizeDp.dp)
    }
}

/** A key button, drawn exactly as the game draws it. */
@Composable
private fun GameKey(
    label: String,
    size: androidx.compose.ui.unit.Dp,
    theme: String,
    opacity: Float,
    selected: Boolean,
) {
    val stroke = if (selected) MaterialTheme.colorScheme.primary else Color(ControlsConfig.strokeArgb(theme))
    Box(
        modifier = Modifier
            .size(size)
            .alpha(opacity)
            .clip(RoundedCornerShape(ControlsConfig.BUTTON_CORNER_DP.dp))
            .background(Color(ControlsConfig.fillArgb(theme)))
            .border(
                width = if (selected) 2.5.dp else ControlsConfig.STROKE_DP.dp,
                color = stroke,
                shape = RoundedCornerShape(ControlsConfig.BUTTON_CORNER_DP.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color(ControlsConfig.textArgb(theme)),
            fontSize = ControlsConfig.BUTTON_TEXT_SP.sp,
            fontWeight = FontWeight.Normal,
        )
    }
}

/** The joystick, drawn exactly as the game draws it. */
@Composable
private fun GameMoveCircle(size: androidx.compose.ui.unit.Dp, theme: String, opacity: Float) {
    val ring = ControlsConfig.STROKE_DP.dp
    Canvas(Modifier.size(size).alpha(opacity)) {
        val r = this.size.minDimension / 2f - ring.toPx()
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(Color(ControlsConfig.fillArgb(theme)), radius = r, center = c)
        drawCircle(Color(ControlsConfig.strokeArgb(theme)), radius = r, center = c, style = Stroke(ring.toPx()))
        drawCircle(Color(ControlsConfig.strokeArgb(theme)), radius = r * 0.35f, center = c)
    }
}

/** The pointer test: the same pointer as the game, moved by drags. */
@Composable
private fun PointerTest(config: ControlsConfig) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursor by remember { mutableStateOf(Offset(120f, 120f)) }
    var leftClicks by remember { mutableIntStateOf(0) }
    var rightClicks by remember { mutableIntStateOf(0) }

    Text(
        text = "Pointer ${cursor.x.toInt()}, ${cursor.y.toInt()}   " +
            "Left clicks $leftClicks   Right clicks $rightClicks",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black)
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { leftClicks++ },
                    onLongPress = { rightClicks++ },
                )
            }
            .pointerInput(config.sensitivity) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    cursor = Offset(
                        (cursor.x + dragAmount.x * config.sensitivity).coerceIn(0f, boxSize.width.toFloat()),
                        (cursor.y + dragAmount.y * config.sensitivity).coerceIn(0f, boxSize.height.toFloat()),
                    )
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawPointer(cursor, config.cursorFill, config.cursorOutline, config.cursorScale)
        }
    }
}

/** Draws the pointer with the same shape, colours and sizes as the game's pointer. */
private fun DrawScope.drawPointer(at: Offset, fill: String, outline: String, scale: Float) {
    val unit = ControlsConfig.CURSOR_UNIT_DP.dp.toPx() * scale
    val p = ControlsConfig.CURSOR_POINTS
    val path = Path().apply {
        moveTo(at.x + p[0] * unit, at.y + p[1] * unit)
        var i = 2
        while (i < p.size) {
            lineTo(at.x + p[i] * unit, at.y + p[i + 1] * unit)
            i += 2
        }
        close()
    }
    drawPath(path, Color(ControlsConfig.cursorFillArgb(fill)))
    val outlineColor = ControlsConfig.cursorOutlineArgb(outline)
    if (outlineColor != 0) {
        drawPath(
            path,
            Color(outlineColor),
            style = Stroke(width = ControlsConfig.STROKE_DP.dp.toPx(), join = StrokeJoin.Round),
        )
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
