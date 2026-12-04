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

/**
 * How the on-screen controls look and what they press. Saved in settings.json.
 * The Controls screen and the game window draw from the same values and the same helpers below,
 * so what you edit is what you get in game.
 */
data class ControlsConfig(
    /** Mouse speed, 0.5 to 2. Used for the pointer in menus and for looking in the world. */
    val sensitivity: Float = 1.427481f,
    /** Invert the vertical direction when looking in the world. */
    val invertLook: Boolean = false,
    /** Size of the mouse pointer, 0.5 to 3. */
    val cursorScale: Float = 0.5f,
    /** Pointer fill: [FILL_WHITE], [FILL_YELLOW] or [FILL_CYAN]. */
    val cursorFill: String = FILL_WHITE,
    /** Pointer outline: [OUTLINE_BLACK], [OUTLINE_WHITE] or [OUTLINE_NONE]. */
    val cursorOutline: String = OUTLINE_BLACK,
    /** Size of the on-screen buttons, 0.7 to 1.5. */
    val buttonScale: Float = 1.0f,
    /** How see-through the buttons are, 0.2 (faint) to 1 (solid). */
    val buttonOpacity: Float = 0.346565f,
    /** Button colours: [THEME_DARK], [THEME_BLUE] or [THEME_LIGHT]. */
    val buttonTheme: String = THEME_DARK,
    /** [MOVE_JOYSTICK], [MOVE_WASD] or [MOVE_NONE]. */
    val movement: String = MOVE_JOYSTICK,
    /** Size of the joystick, 0.6 to 1.6, on top of the button size. */
    val joystickScale: Float = 1.028244f,
    /** How far the joystick must move before a key counts as pressed, 0.05 to 0.6. */
    val deadZone: Float = 0.25f,
    /** Milliseconds a finger must rest before it holds the left button in the world, 150 to 800. */
    val longPressMs: Int = 350,
    /** A short buzz when an on-screen button is pressed. */
    val hapticFeedback: Boolean = true,
    /** A quick tap in the world clicks (attack or break). Off stops accidental hits; menus still work. */
    val tapToClick: Boolean = true,
    /** Pushing the joystick all the way forward also holds the sprint key. */
    val joystickSprint: Boolean = false,
    /** Tapping the hotbar at the bottom of the game picks that slot, like in PojavLauncher. */
    val hotbarTap: Boolean = true,
    /** Centre of the movement control (joystick or WASD keys), as fractions of the screen. */
    val joystickX: Float = 0.125916f,
    val joystickY: Float = 0.786109f,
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

    fun withLabel(id: String, label: String): ControlsConfig =
        copy(buttons = buttons.map { if (it.id == id) it.copy(label = label.take(MAX_LABEL)) else it })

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
            .put("invertLook", invertLook)
            .put("cursorScale", cursorScale.toDouble())
            .put("cursorFill", cursorFill)
            .put("cursorOutline", cursorOutline)
            .put("buttonScale", buttonScale.toDouble())
            .put("buttonOpacity", buttonOpacity.toDouble())
            .put("buttonTheme", buttonTheme)
            .put("movement", movement)
            .put("joystickScale", joystickScale.toDouble())
            .put("deadZone", deadZone.toDouble())
            .put("longPressMs", longPressMs)
            .put("hapticFeedback", hapticFeedback)
            .put("tapToClick", tapToClick)
            .put("joystickSprint", joystickSprint)
            .put("hotbarTap", hotbarTap)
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
        const val MAX_LABEL = 8

        const val FILL_WHITE = "white"
        const val FILL_YELLOW = "yellow"
        const val FILL_CYAN = "cyan"
        const val OUTLINE_BLACK = "black"
        const val OUTLINE_WHITE = "white"
        const val OUTLINE_NONE = "none"
        const val THEME_DARK = "dark"
        const val THEME_BLUE = "blue"
        const val THEME_LIGHT = "light"

        /** Base sizes in dp, used by both the game window and the Controls screen. */
        const val BUTTON_DP = 52f
        const val JOYSTICK_DP = 120f
        const val BUTTON_CORNER_DP = 10f
        const val BUTTON_TEXT_SP = 12f
        const val STROKE_DP = 1.5f
        /** Spacing of the W A S D keys, as a multiple of one key's size. */
        const val WASD_STEP = 1.05f

        /** Keys a button can press. MOUSE_* and SCROLL_* are mouse actions, the rest are keys. */
        val KEYS: List<String> = listOf(
            "W", "A", "S", "D", "E", "Q", "F", "T", "G", "R", "C", "X", "Z", "/",
            "B", "H", "I", "J", "K", "L", "M", "N", "O", "P", "U", "V", "Y",
            "SPACE", "SHIFT", "CTRL", "ALT", "ESC", "TAB", "ENTER", "BACKSPACE",
            "UP", "DOWN", "LEFT", "RIGHT",
            "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
            "MOUSE_LEFT", "MOUSE_RIGHT", "MOUSE_MIDDLE", "SCROLL_UP", "SCROLL_DOWN",
            "KEYBOARD",
        )

        /**
         * The pointer outline in units. Multiply by the pointer unit (1.7 dp times the pointer size).
         * Pairs of x, y. The tip is at 0, 0.
         */
        @JvmField
        val CURSOR_POINTS: FloatArray = floatArrayOf(
            0f, 0f,
            0f, 16.5f,
            4.2f, 12.6f,
            7.2f, 19.5f,
            9.7f, 18.4f,
            6.8f, 11.8f,
            12f, 11.8f,
        )
        const val CURSOR_UNIT_DP = 1.7f

        /** Text shown on a button. Gameplay names match the reference layout, the rest is the key. */
        @JvmStatic
        fun labelFor(key: String): String = when (key) {
            "MOUSE_LEFT" -> "PRI"
            "MOUSE_RIGHT" -> "SEC"
            "MOUSE_MIDDLE" -> "MID"
            "SCROLL_UP" -> "HOT-"
            "SCROLL_DOWN" -> "HOT+"
            "KEYBOARD" -> "KBD"
            "SPACE" -> "JUMP"
            "SHIFT" -> "SNEAK"
            "CTRL" -> "SPRINT"
            "BACKSPACE" -> "BKSP"
            "UP" -> "▲"
            "DOWN" -> "▼"
            "LEFT" -> "◀"
            "RIGHT" -> "▶"
            else -> key
        }

        /** Background of a button, as ARGB, for the chosen theme. */
        @JvmStatic
        fun fillArgb(theme: String): Int = when (theme) {
            THEME_BLUE -> 0xAA2B3566.toInt()
            THEME_LIGHT -> 0x99FFFFFF.toInt()
            else -> 0x66000000
        }

        /** Border of a button, as ARGB, for the chosen theme. */
        @JvmStatic
        fun strokeArgb(theme: String): Int = when (theme) {
            THEME_LIGHT -> 0xCC202020.toInt()
            else -> 0xCCFFFFFF.toInt()
        }

        /** Label colour of a button, as ARGB, for the chosen theme. */
        @JvmStatic
        fun textArgb(theme: String): Int = when (theme) {
            THEME_LIGHT -> 0xFF1A1A1A.toInt()
            else -> 0xFFFFFFFF.toInt()
        }

        /** Pointer fill colour, as ARGB. */
        @JvmStatic
        fun cursorFillArgb(name: String): Int = when (name) {
            FILL_YELLOW -> 0xFFFFE14D.toInt()
            FILL_CYAN -> 0xFF4DD8FF.toInt()
            else -> 0xFFFFFFFF.toInt()
        }

        /** Pointer outline colour, as ARGB. Returns 0 when there is no outline. */
        @JvmStatic
        fun cursorOutlineArgb(name: String): Int = when (name) {
            OUTLINE_WHITE -> 0xFFFFFFFF.toInt()
            OUTLINE_NONE -> 0
            else -> 0xFF000000.toInt()
        }

        /**
         * The layout from the reference screenshots: ESC top-left, the joystick bottom-left, PRI and
         * SEC beside it, JUMP and SNEAK on the right and INV at the bottom. The small row along the
         * top (DEBUG, CHAT, LIST, 3RD and the on-screen keyboard) follows PojavLauncher's default.
         */
        fun defaultButtons(): List<TouchButton> = listOf(
            TouchButton("esc", "ESC", "ESC", 0.047079f, 0.081877f, 0.841221f),
            TouchButton("sec", "SEC", "MOUSE_RIGHT", 0.686478f, 0.511769f),
            TouchButton("pri", "PRI", "MOUSE_LEFT", 0.766532f, 0.512249f),
            TouchButton("jump", "JUMP", "SPACE", 0.899717f, 0.570061f),
            TouchButton("sneak", "SNEAK", "SHIFT", 0.899223f, 0.708777f),
            TouchButton("inv", "INV", "E", 0.78f, 0.88f),
            TouchButton("f3", "DEBUG", "F3", 0.14f, 0.081877f, 0.841221f),
            TouchButton("chat", "CHAT", "T", 0.22f, 0.081877f, 0.841221f),
            TouchButton("list", "LIST", "TAB", 0.30f, 0.081877f, 0.841221f),
            TouchButton("third", "3RD", "F5", 0.38f, 0.081877f, 0.841221f),
            TouchButton("kbd", "KBD", "KEYBOARD", 0.46f, 0.081877f, 0.841221f),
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
                invertLook = o.optBoolean("invertLook", false),
                cursorScale = o.optDouble("cursorScale", 1.0).toFloat().coerceIn(0.5f, 3f),
                cursorFill = o.optString("cursorFill", FILL_WHITE).takeIf { it in listOf(FILL_WHITE, FILL_YELLOW, FILL_CYAN) }
                    ?: FILL_WHITE,
                cursorOutline = o.optString("cursorOutline", OUTLINE_BLACK)
                    .takeIf { it in listOf(OUTLINE_BLACK, OUTLINE_WHITE, OUTLINE_NONE) } ?: OUTLINE_BLACK,
                buttonScale = o.optDouble("buttonScale", 1.0).toFloat().coerceIn(0.7f, 1.5f),
                buttonOpacity = o.optDouble("buttonOpacity", 0.6).toFloat().coerceIn(0.2f, 1f),
                buttonTheme = o.optString("buttonTheme", THEME_DARK)
                    .takeIf { it in listOf(THEME_DARK, THEME_BLUE, THEME_LIGHT) } ?: THEME_DARK,
                movement = movement,
                joystickScale = o.optDouble("joystickScale", 1.0).toFloat().coerceIn(0.6f, 1.6f),
                deadZone = o.optDouble("deadZone", 0.25).toFloat().coerceIn(0.05f, 0.6f),
                longPressMs = o.optInt("longPressMs", 350).coerceIn(150, 800),
                hapticFeedback = o.optBoolean("hapticFeedback", true),
                tapToClick = o.optBoolean("tapToClick", true),
                joystickSprint = o.optBoolean("joystickSprint", false),
                hotbarTap = o.optBoolean("hotbarTap", true),
                joystickX = o.optDouble("joystickX", 0.16).toFloat().coerceIn(0f, 1f),
                joystickY = o.optDouble("joystickY", 0.7).toFloat().coerceIn(0f, 1f),
                buttons = buttons.take(MAX_BUTTONS),
            )
        }
    }
}
