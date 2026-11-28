package dev.visualpakku.desktop.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** App-specific colors that Material's scheme has no slot for. */
@Immutable
data class ExtraColors(
    val sidebar: Color,
    val card: Color,
    val cardHover: Color,
    val muted: Color,
    val subtle: Color,
    val modrinth: Color,
    val curseForge: Color,
    val github: Color,
    val sideClient: Color,
    val sideServer: Color,
    val sideBoth: Color,
    val warning: Color,
)

private val Ink = Color(0xFF0E1014)
private val Slate = Color(0xFF14171D)
private val Card = Color(0xFF1A1E26)
private val CardHover = Color(0xFF20252F)
private val Line = Color(0xFF2A303B)
private val Text = Color(0xFFE6E8EE)
private val Muted = Color(0xFF9AA1AF)
private val Subtle = Color(0xFF6B7280)
private val Violet = Color(0xFFB49CFF)

private val DarkScheme = darkColorScheme(
    primary = Violet,
    onPrimary = Color(0xFF1B1235),
    primaryContainer = Color(0xFF2E2552),
    onPrimaryContainer = Color(0xFFE4DBFF),
    secondary = Color(0xFF7FD1C3),
    background = Ink,
    onBackground = Text,
    surface = Slate,
    onSurface = Text,
    surfaceVariant = Card,
    onSurfaceVariant = Muted,
    outline = Line,
    outlineVariant = Line,
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF3B1D1D),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE6E8EE),
    inverseOnSurface = Ink,
)

private val DarkExtras = ExtraColors(
    sidebar = Slate,
    card = Card,
    cardHover = CardHover,
    muted = Muted,
    subtle = Subtle,
    modrinth = Color(0xFF5CC9A7),
    curseForge = Color(0xFFF08A6C),
    github = Color(0xFFB8C0CC),
    sideClient = Color(0xFF7DB4FF),
    sideServer = Color(0xFFF2C46D),
    sideBoth = Color(0xFFB9A8FF),
    warning = Color(0xFFF2C46D),
)

val LocalExtraColors = staticCompositionLocalOf { DarkExtras }

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
}

private val Inter = FontFamily(
    Font("fonts/inter-400.ttf", FontWeight.Normal),
    Font("fonts/inter-500.ttf", FontWeight.Medium),
    Font("fonts/inter-600.ttf", FontWeight.SemiBold),
    Font("fonts/inter-700.ttf", FontWeight.Bold),
)

private fun TextStyle.inter() = copy(fontFamily = Inter)

private val AppTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.inter(), displayMedium = displayMedium.inter(), displaySmall = displaySmall.inter(),
        headlineLarge = headlineLarge.inter(), headlineMedium = headlineMedium.inter(),
        titleLarge = titleLarge.inter().copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        bodyLarge = bodyLarge.inter(), bodyMedium = bodyMedium.inter(), bodySmall = bodySmall.inter(),
        labelLarge = labelLarge.inter().copy(fontWeight = FontWeight.Medium), labelMedium = labelMedium.inter(),
    ).copy(
        headlineSmall = headlineSmall.inter().copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.3).sp),
        titleMedium = titleMedium.inter().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.inter().copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontFamily = Inter, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
fun VisualPakkuTheme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalExtraColors provides DarkExtras) {
        MaterialTheme(colorScheme = DarkScheme, typography = AppTypography, shapes = AppShapes) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides DarkScheme.onBackground,
                content = content,
            )
        }
    }
}
