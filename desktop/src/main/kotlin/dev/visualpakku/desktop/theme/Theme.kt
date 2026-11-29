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

/**
 * Visual Pakku's own "subtle Minecraft" look: deepslate greys, grass green accent, ore colours for
 * status, bevelled block buttons and a pixel font (Monocraft) for headings. No Mojang assets.
 */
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
    /** Top/left and bottom/right edges of bevelled blocks. */
    val bevelLight: Color,
    val bevelDark: Color,
    /** Pending (staged, not yet applied) changes. */
    val pending: Color,
)

// Deepslate
private val Deep0 = Color(0xFF141417)
private val Deep1 = Color(0xFF1B1B20)
private val Deep2 = Color(0xFF232329)
private val Deep3 = Color(0xFF2C2C33)
private val Line = Color(0xFF3A3A43)
private val Text = Color(0xFFE9E7E1)
private val Muted = Color(0xFFA8A59C)
private val Subtle = Color(0xFF75736C)
// Ores / blocks
private val Grass = Color(0xFF7BC74D)
private val Diamond = Color(0xFF5FD8DA)
private val Gold = Color(0xFFF2C53D)
private val Redstone = Color(0xFFE8574F)
private val Lapis = Color(0xFF6C93F0)
private val Copper = Color(0xFFE0894A)
private val Amethyst = Color(0xFFB792F2)

private val DarkScheme = darkColorScheme(
    primary = Grass,
    onPrimary = Color(0xFF13200B),
    primaryContainer = Color(0xFF2E4321),
    onPrimaryContainer = Color(0xFFD5F2C2),
    secondary = Diamond,
    tertiary = Gold,
    background = Deep0,
    onBackground = Text,
    surface = Deep1,
    onSurface = Text,
    surfaceVariant = Deep2,
    onSurfaceVariant = Muted,
    outline = Line,
    outlineVariant = Line,
    error = Redstone,
    errorContainer = Color(0xFF3E1C1A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Text,
    inverseOnSurface = Deep0,
)

private val DarkExtras = ExtraColors(
    sidebar = Deep1,
    card = Deep2,
    cardHover = Deep3,
    muted = Muted,
    subtle = Subtle,
    modrinth = Color(0xFF4FCB94),
    curseForge = Color(0xFFF0865C),
    github = Color(0xFFC3C1BA),
    sideClient = Lapis,
    sideServer = Copper,
    sideBoth = Amethyst,
    warning = Gold,
    bevelLight = Color(0x33FFFFFF),
    bevelDark = Color(0x66000000),
    pending = Gold,
)

val LocalExtraColors = staticCompositionLocalOf { DarkExtras }

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
    /** Window background as AWT colour, so native window paints never flash white. */
    val windowBackground = java.awt.Color(0x14, 0x14, 0x17)
}

private val Inter = FontFamily(
    Font("fonts/inter-400.ttf", FontWeight.Normal),
    Font("fonts/inter-500.ttf", FontWeight.Medium),
    Font("fonts/inter-600.ttf", FontWeight.SemiBold),
    Font("fonts/inter-700.ttf", FontWeight.Bold),
)

/** The pixel face as a label: primary buttons and tabs. */
val PixelLabel: TextStyle get() = TextStyle(fontFamily = Pixel, fontWeight = FontWeight.Normal, fontSize = 13.sp, letterSpacing = 0.sp)

/** Pixel font for headings, tabs and the primary button. Body text stays Inter for readability. */
val Pixel = FontFamily(
    Font("fonts/monocraft-regular.ttf", FontWeight.Normal),
    Font("fonts/monocraft-bold.ttf", FontWeight.Bold),
)

private fun TextStyle.inter() = copy(fontFamily = Inter)
private fun TextStyle.pixel(size: Int) = copy(fontFamily = Pixel, fontWeight = FontWeight.Normal, fontSize = size.sp, letterSpacing = 0.sp)

private val AppTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.pixel(40), displayMedium = displayMedium.pixel(32), displaySmall = displaySmall.pixel(26),
        headlineLarge = headlineLarge.pixel(26), headlineMedium = headlineMedium.pixel(22), headlineSmall = headlineSmall.pixel(19),
        titleLarge = titleLarge.pixel(17),
        titleMedium = titleMedium.inter().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.inter().copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.inter(), bodyMedium = bodyMedium.inter(), bodySmall = bodySmall.inter(),
        // Inter for buttons, links and controls; the pixel face is reserved for titles, tabs and the
        // one primary button per view (PixelLabel), so it still stands out.
        labelLarge = labelLarge.inter().copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
        labelMedium = labelMedium.inter().copy(fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = Inter, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    )
}

/** Blockier corners than Material's defaults. */
private val AppShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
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
