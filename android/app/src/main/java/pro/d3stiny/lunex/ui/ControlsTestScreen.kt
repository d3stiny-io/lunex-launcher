package pro.d3stiny.lunex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@Composable
fun ControlsTestScreen() {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursor by remember { mutableStateOf(Offset(200f, 200f)) }
    var leftClicks by remember { mutableIntStateOf(0) }
    var rightClicks by remember { mutableIntStateOf(0) }
    val fill = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Virtual mouse test",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "Drag to move the cursor, tap to left-click, long-press to right-click. " +
                "This is an input test: it is not connected to a game yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Cursor ${cursor.x.toInt()}, ${cursor.y.toInt()}   " +
                "Left clicks $leftClicks   Right clicks $rightClicks",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .onSizeChanged { boxSize = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { leftClicks++ },
                        onLongPress = { rightClicks++ },
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        cursor = Offset(
                            (cursor.x + dragAmount.x).coerceIn(0f, boxSize.width.toFloat()),
                            (cursor.y + dragAmount.y).coerceIn(0f, boxSize.height.toFloat()),
                        )
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCursor(cursor, fill)
            }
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
