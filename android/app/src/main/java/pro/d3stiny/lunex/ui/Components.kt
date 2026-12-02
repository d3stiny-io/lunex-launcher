package pro.d3stiny.lunex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

val RustColor = Color(0xFFD9653B)

/** Marks anything that comes from a fan-made Rust implementation. */
@Composable
fun RustTag(modifier: Modifier = Modifier) {
    Text(
        text = "RUST",
        modifier = modifier
            .background(RustColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF1A0B05),
    )
}

@Composable
fun LunexLogo(modifier: Modifier = Modifier) {
    val moon = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val r = size.minDimension / 2f
        drawCircle(color = moon, radius = r * 0.9f)
        drawCircle(
            color = bg,
            radius = r * 0.75f,
            center = Offset(center.x + r * 0.35f, center.y - r * 0.2f),
        )
    }
}

/** The Lunex mark for the side rail and header: a rounded square with an "L". */
@Composable
fun RailMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "L",
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
