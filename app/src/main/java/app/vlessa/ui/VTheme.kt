package app.vlessa.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Vlessa's palette: one dark scheme, the look of 1.x. */
object V {
    val bg = Color(0xFF0B0C10)
    val surface = Color(0xFF14161C)
    val card = Color(0xFF1F2128)
    val line = Color(0xFF2A2D36)
    val text = Color(0xFFE8EAEE)
    val muted = Color(0xFF8C919B)
    val primary = Color(0xFFC9CED6)
    val onPrimary = Color(0xFF0B0C10)
    val accent = Color(0xFF3FA9E0)
    val green = Color(0xFF3FB950)
    val amber = Color(0xFFE3B341)
    val red = Color(0xFFF0605A)
    val logo = Color(0xFF8B7CF6)
}

private val scheme = darkColorScheme(
    primary = V.primary,
    onPrimary = V.onPrimary,
    secondary = V.accent,
    background = V.bg,
    onBackground = V.text,
    surface = V.surface,
    onSurface = V.text,
    surfaceVariant = V.card,
    onSurfaceVariant = V.muted,
    surfaceContainer = V.surface,
    surfaceContainerHigh = V.card,
    surfaceContainerHighest = V.card,
    outline = V.line,
    outlineVariant = V.line,
    error = V.red,
)

private val type = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun VTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = type, content = content)
