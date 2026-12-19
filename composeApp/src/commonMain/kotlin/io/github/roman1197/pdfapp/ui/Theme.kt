package io.github.roman1197.pdfapp.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The visual directions from the design doc; picked in Settings. */
enum class AppTheme(val label: String) { CleanPaper("Clean paper"), Ink("Ink (dark)"), Stationery("Stationery"), Sakura("Sakura") }

private val CleanPaper = lightColorScheme(
    primary = Color(0xFF2F6FEB), onPrimary = Color.White,
    background = Color.White, onBackground = Color(0xFF1F2328),
    surface = Color.White, onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFF6F8FA), onSurfaceVariant = Color(0xFF59636E),
    outline = Color(0xFFD1D9E0),
)

private val Ink = darkColorScheme(
    primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF00201C),
    background = Color(0xFF0E1116), onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF0E1116), onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF161B22), onSurfaceVariant = Color(0xFF9AA4AF),
    outline = Color(0xFF30363D),
)

private val Stationery = lightColorScheme(
    primary = Color(0xFF1E3A5F), onPrimary = Color.White,
    secondary = Color(0xFFC2410C),
    background = Color(0xFFFAF6EE), onBackground = Color(0xFF1E3A5F),
    surface = Color(0xFFFAF6EE), onSurface = Color(0xFF1E3A5F),
    surfaceVariant = Color(0xFFF1EADB), onSurfaceVariant = Color(0xFF5B6B7F),
    outline = Color(0xFFD8CFBD),
)

private val Sakura = lightColorScheme(
    primary = Color(0xFFE5487A), onPrimary = Color.White,
    background = Color(0xFFFFFBFC), onBackground = Color(0xFF2B2B2E),
    surface = Color(0xFFFFFBFC), onSurface = Color(0xFF2B2B2E),
    surfaceVariant = Color(0xFFFCEEF2), onSurfaceVariant = Color(0xFF6B5E63),
    outline = Color(0xFFF3C9D6),
)

fun AppTheme.colors(): ColorScheme = when (this) {
    AppTheme.CleanPaper -> CleanPaper
    AppTheme.Ink -> Ink
    AppTheme.Stationery -> Stationery
    AppTheme.Sakura -> Sakura
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
)

@Composable
fun PdfAppTheme(theme: AppTheme = AppTheme.CleanPaper, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = theme.colors(), shapes = AppShapes, content = content)
}
