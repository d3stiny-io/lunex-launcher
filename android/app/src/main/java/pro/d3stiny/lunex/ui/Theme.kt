package pro.d3stiny.lunex.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LunexColors = darkColorScheme(
    primary = Color(0xFF8B9CFF),
    onPrimary = Color(0xFF0B1020),
    background = Color(0xFF0B1020),
    onBackground = Color(0xFFE8EAF6),
    surface = Color(0xFF141A2E),
    onSurface = Color(0xFFE8EAF6),
    surfaceVariant = Color(0xFF1B2340),
    onSurfaceVariant = Color(0xFFB4BAD6),
    // The selected rail item and tonal buttons use this, so it reads as a soft pill.
    secondaryContainer = Color(0xFF2B3566),
    onSecondaryContainer = Color(0xFFE0E4FF),
)

@Composable
fun LunexTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LunexColors, content = content)
}
