package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Direction 1, "Clean paper": white, graphite #1F2328, one blue accent #2F6FEB, 12 radius. */
private val CleanPaper = lightColorScheme(
    primary = Color(0xFF2F6FEB),
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color(0xFF1F2328),
    surface = Color.White,
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFF6F8FA),
    onSurfaceVariant = Color(0xFF59636E),
    outline = Color(0xFFD1D9E0),
)

private val CleanPaperShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
)

@Composable
fun PdfAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CleanPaper, shapes = CleanPaperShapes, content = content)
}
