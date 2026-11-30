package pro.d3stiny.lunex

import org.json.JSONArray
import org.json.JSONObject

/** One on-screen touch button: where it sits (fractions of the area) and the key it presses. */
data class TouchButton(
    val id: String,
    val label: String,
    val key: String,
    val x: Float,
    val y: Float,
)

/** How the on-screen controls look and what they press. Saved in settings.json. */
data class ControlsConfig(
    /** Mouse pad speed, 0.5 to 2. */
    val sensitivity: Float = 1.0f,
    /** Size of the on-screen buttons, 0.7 to 1.5. */
    val buttonScale: Float = 1.0f,
    val joystickEnabled: Boolean = true,
    val joystickX: Float = 0.16f,
    val joystickY: Float = 0.7f,
    val buttons: List<TouchButton> = defaultButtons(),
) {
    /** Moves the joystick or a button by a fraction of the area, keeping it on screen. */
    fun moved(id: String, dx: Float, dy: Float): ControlsConfig =
        if (id == JOYSTICK_ID) {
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
        copy(buttons = buttons.map { if (it.id == id) it.copy(key = key) else it })

    fun toJson(): JSONObject {
        val list = JSONArray()
        buttons.forEach { b ->
            list.put(
                JSONObject()
                    .put("id", b.id)
                    .put("label", b.label)
                    .put("key", b.key)
                    .put("x", b.x.toDouble())
                    .put("y", b.y.toDouble()),
            )
        }
        return JSONObject()
            .put("sensitivity", sensitivity.toDouble())
            .put("buttonScale", buttonScale.toDouble())
            .put("joystickEnabled", joystickEnabled)
            .put("joystickX", joystickX.toDouble())
            .put("joystickY", joystickY.toDouble())
            .put("buttons", list)
    }

    companion object {
        const val JOYSTICK_ID = "joystick"

        /** Keys a button can press. Mouse entries are for the game's mouse buttons. */
        val KEYS = listOf(
            "W", "A", "S", "D", "E", "Q", "F", "SPACE", "SHIFT", "CTRL", "ESC", "TAB",
            "MOUSE_LEFT", "MOUSE_RIGHT", "MOUSE_MIDDLE",
        )

        fun defaultButtons(): List<TouchButton> = listOf(
            TouchButton("jump", "Jump", "SPACE", 0.90f, 0.62f),
            TouchButton("sneak", "Sneak", "SHIFT", 0.90f, 0.82f),
            TouchButton("attack", "Attack", "MOUSE_LEFT", 0.74f, 0.62f),
            TouchButton("use", "Use", "MOUSE_RIGHT", 0.74f, 0.82f),
            TouchButton("inventory", "Inventory", "E", 0.58f, 0.90f),
            TouchButton("drop", "Drop", "Q", 0.90f, 0.42f),
        )

        fun fromJson(o: JSONObject?): ControlsConfig {
            if (o == null) return ControlsConfig()
            val defaults = defaultButtons()
            val list = o.optJSONArray("buttons")
            val buttons = if (list == null) {
                defaults
            } else {
                List(list.length()) { i ->
                    val b = list.getJSONObject(i)
                    TouchButton(
                        id = b.getString("id"),
                        label = b.getString("label"),
                        key = b.optString("key").takeIf { it in KEYS } ?: "E",
                        x = b.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                        y = b.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                    )
                }
            }
            return ControlsConfig(
                sensitivity = o.optDouble("sensitivity", 1.0).toFloat().coerceIn(0.5f, 2f),
                buttonScale = o.optDouble("buttonScale", 1.0).toFloat().coerceIn(0.7f, 1.5f),
                joystickEnabled = o.optBoolean("joystickEnabled", true),
                joystickX = o.optDouble("joystickX", 0.16).toFloat().coerceIn(0f, 1f),
                joystickY = o.optDouble("joystickY", 0.7).toFloat().coerceIn(0f, 1f),
                buttons = buttons,
            )
        }
    }
}
