package pro.d3stiny.lunex

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One on-screen button: where it sits (fractions of the screen), what it presses and its size. */
data class TouchButton(
    val id: String,
    val label: String,
    val key: String,
    val x: Float,
    val y: Float,
    /** Size on top of the global button size, 0.5 to 2. */
    val size: Float = 1f,
)

/** How the on-screen controls look and what they press. Saved in settings.json. */
data class ControlsConfig(
    /** Mouse speed, 0.5 to 2. Used for the pointer in menus and for looking in the world. */
    val sensitivity: Float = 1.0f,
    /** Size of the mouse pointer, 0.5 to 3. */
    val cursorScale: Float = 1.0f,
    /** Size of the on-screen buttons, 0.7 to 1.5. */
    val buttonScale: Float = 1.0f,
    /** [MOVE_JOYSTICK], [MOVE_WASD] or [MOVE_NONE]. */
    val movement: String = MOVE_JOYSTICK,
    /** Centre of the movement control (joystick or WASD keys), as fractions of the screen. */
    val joystickX: Float = 0.16f,
    val joystickY: Float = 0.7f,
    val buttons: List<TouchButton> = defaultButtons(),
) {
    /** Moves the movement control or a button by a fraction of the screen, keeping it on screen. */
    fun moved(id: String, dx: Float, dy: Float): ControlsConfig =
        if (id == MOVE_ID) {
            copy(
                joystickX = (joystickX + dx).coerceIn(0f, 1f),
                joystickY = (joystickY + dy).coerceIn(0f, 1f),
            )
        } else {
            copy(
                buttons = buttons.map { b ->
                    if (b.id == id) {
                        b.copy(x = (b.x + dx).coerceIn(0f, 1f), y = (b.y + dy).coerceIn(0f, 1f))
                    } else {
                        b
                    }
                },
            )
        }

    fun withKey(id: String, key: String): ControlsConfig =
        copy(buttons = buttons.map { if (it.id == id) it.copy(key = key, label = labelFor(key)) else it })

    fun withSize(id: String, size: Float): ControlsConfig =
        copy(buttons = buttons.map { if (it.id == id) it.copy(size = size.coerceIn(0.5f, 2f)) else it })

    /** Adds a button in the middle of the screen. Returns the new config and the new button's id. */
    fun addButton(key: String): Pair<ControlsConfig, String> {
        if (buttons.size >= MAX_BUTTONS) return Pair(this, "")
        val id = "b" + UUID.randomUUID().toString().take(8)
        val button = TouchButton(id, labelFor(key), key, 0.5f, 0.5f)
        return Pair(copy(buttons = buttons + button), id)
    }

    fun removed(id: String): ControlsConfig = copy(buttons = buttons.filter { it.id != id })

    fun withMovement(mode: String): ControlsConfig = copy(movement = mode)

    fun toJson(): JSONObject {
        val list = JSONArray()
        buttons.forEach { b ->
            list.put(
                JSONObject()
                    .put("id", b.id)
                    .put("label", b.label)
                    .put("key", b.key)
                    .put("x", b.x.toDouble())
                    .put("y", b.y.toDouble())
                    .put("size", b.size.toDouble()),
            )
        }
        return JSONObject()
            .put("sensitivity", sensitivity.toDouble())
            .put("cursorScale", cursorScale.toDouble())
            .put("buttonScale", buttonScale.toDouble())
            .put("movement", movement)
            .put("joystickX", joystickX.toDouble())
            .put("joystickY", joystickY.toDouble())
            .put("buttons", list)
    }

    companion object {
        const val MOVE_ID = "move"
        const val MOVE_JOYSTICK = "joystick"
        const val MOVE_WASD = "wasd"
        const val MOVE_NONE = "none"
        const val MAX_BUTTONS = 24

        /** Keys a button can press. MOUSE_* and SCROLL_* are mouse actions, the rest are keys. */
        val KEYS: List<String> = listOf(
            "W", "A", "S", "D", "E", "Q", "F", "T", "G", "R", "C", "X", "Z", "/",
            "SPACE", "SHIFT", "CTRL", "ALT", "ESC", "TAB", "ENTER", "BACKSPACE",
            "F1", "F3", "F5", "F7", "F12",
            "1", "2", "3", "4", "5", "6", "7", "8", "9",
            "MOUSE_LEFT", "MOUSE_RIGHT", "MOUSE_MIDDLE", "SCROLL_UP", "SCROLL_DOWN",
        )

        /** Text shown on a button. Gameplay names match the reference layout, the rest is the key. */
        @JvmStatic
        fun labelFor(key: String): String = when (key) {
            "MOUSE_LEFT" -> "PRI"
            "MOUSE_RIGHT" -> "SEC"
            "MOUSE_MIDDLE" -> "MID"
            "SCROLL_UP" -> "HOT-"
            "SCROLL_DOWN" -> "HOT+"
            "SPACE" -> "JUMP"
            "SHIFT" -> "SNEAK"
            "CTRL" -> "SPRINT"
            "BACKSPACE" -> "BKSP"
            else -> key
        }

        fun defaultButtons(): List<TouchButton> = listOf(
            TouchButton("pri", "PRI", "MOUSE_LEFT", 0.10f, 0.22f),
            TouchButton("sec", "SEC", "MOUSE_RIGHT", 0.20f, 0.22f),
            TouchButton("f3", "F3", "F3", 0.36f, 0.06f),
            TouchButton("f5", "F5", "F5", 0.46f, 0.06f),
            TouchButton("chat", "T", "T", 0.56f, 0.06f),
            TouchButton("tab", "TAB", "TAB", 0.66f, 0.06f),
            TouchButton("esc", "ESC", "ESC", 0.84f, 0.08f),
            TouchButton("mid", "MID", "MOUSE_MIDDLE", 0.92f, 0.22f),
            TouchButton("jump", "JUMP", "SPACE", 0.84f, 0.38f),
            TouchButton("sneak", "SNEAK", "SHIFT", 0.90f, 0.84f),
            TouchButton("inv", "INV", "E", 0.66f, 0.90f),
            TouchButton("cmd", "/", "/", 0.58f, 0.62f),
            TouchButton("drop", "Q", "Q", 0.76f, 0.62f),
        )

        fun fromJson(o: JSONObject?): ControlsConfig {
            if (o == null) return ControlsConfig()
            val list = o.optJSONArray("buttons")
            val buttons = if (list == null) {
                defaultButtons()
            } else {
                List(list.length()) { i ->
                    val b = list.getJSONObject(i)
                    val key = b.optString("key").takeIf { it in KEYS } ?: "E"
                    TouchButton(
                        id = b.getString("id"),
                        label = b.optString("label").ifEmpty { labelFor(key) },
                        key = key,
                        x = b.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                        y = b.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                        size = b.optDouble("size", 1.0).toFloat().coerceIn(0.5f, 2f),
                    )
                }
            }
            // Settings saved before the movement modes existed only had joystickEnabled.
            val movement = o.optString("movement").takeIf { it in listOf(MOVE_JOYSTICK, MOVE_WASD, MOVE_NONE) }
                ?: if (o.optBoolean("joystickEnabled", true)) MOVE_JOYSTICK else MOVE_NONE
            return ControlsConfig(
                sensitivity = o.optDouble("sensitivity", 1.0).toFloat().coerceIn(0.5f, 2f),
                cursorScale = o.optDouble("cursorScale", 1.0).toFloat().coerceIn(0.5f, 3f),
                buttonScale = o.optDouble("buttonScale", 1.0).toFloat().coerceIn(0.7f, 1.5f),
                movement = movement,
                joystickX = o.optDouble("joystickX", 0.16).toFloat().coerceIn(0f, 1f),
                joystickY = o.optDouble("joystickY", 0.7).toFloat().coerceIn(0f, 1f),
                buttons = buttons.take(MAX_BUTTONS),
            )
        }
    }
}
