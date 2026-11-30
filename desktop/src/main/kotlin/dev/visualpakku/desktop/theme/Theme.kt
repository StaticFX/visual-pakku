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
    /** Inset fields, checkbox/switch tracks: like Minecraft's chat and anvil boxes. */
    val slot: Color,
    /** The 1dp outer edge of blocks and panels. */
    val outlineHard: Color,
)

// Neutral deepslate / stone greys (no blue tint, so the grass green doesn't look acidic)
private val Deep0 = Color(0xFF151515)
private val Deep1 = Color(0xFF1C1C1C)
private val Deep2 = Color(0xFF242424)
private val Deep3 = Color(0xFF2E2E2E)
private val Line = Color(0xFF3A3A3A)
private val Slot = Color(0xFF0F0F0F)
private val Text = Color(0xFFE8E6E1)
private val Muted = Color(0xFFA8A59C)
private val Subtle = Color(0xFF75736C)
// Status: green does/ok, amber warns, red errors, gold is only for planned changes
private val Grass = Color(0xFF7BC74D)
private val Amber = Color(0xFFE0A93B)
private val Gold = Color(0xFFE8C547)
private val Redstone = Color(0xFFE0625A)

private val DarkScheme = darkColorScheme(
    primary = Grass,
    onPrimary = Color(0xFF13200B),
    primaryContainer = Color(0xFF24341B),
    onPrimaryContainer = Color(0xFFD5F2C2),
    // no second accent: updates and "new" things are green too
    secondary = Grass,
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
    errorContainer = Color(0xFF3F1F1B),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Text,
    inverseOnSurface = Deep0,
    // menus and popups use these: plain surface, no tonal tint
    surfaceContainer = Deep1, surfaceContainerLow = Deep1, surfaceContainerHigh = Deep1, surfaceContainerHighest = Deep2,
    surfaceContainerLowest = Deep0, surfaceBright = Deep2, surfaceDim = Deep0, surfaceTint = Color.Transparent,
)

private val DarkExtras = ExtraColors(
    sidebar = Deep1,
    card = Deep2,
    cardHover = Deep3,
    muted = Muted,
    subtle = Subtle,
    modrinth = Color(0xFF5BB98B),
    curseForge = Color(0xFFD9825A),
    github = Color(0xFFC3C1BA),
    // sides carry no hue: client/server are quiet text, "both" (the default) quieter still
    sideClient = Muted,
    sideServer = Muted,
    sideBoth = Subtle,
    warning = Amber,
    bevelLight = Color(0x17FFFFFF),
    bevelDark = Color(0x66000000),
    pending = Gold,
    slot = Slot,
    outlineHard = Color(0x99000000),
)

val LocalExtraColors = staticCompositionLocalOf { DarkExtras }

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
    /** Window background as AWT colour, so native window paints never flash white. */
    val windowBackground = java.awt.Color(0x15, 0x15, 0x15)
}

private val Inter = FontFamily(
    Font("fonts/inter-400.ttf", FontWeight.Normal),
    Font("fonts/inter-500.ttf", FontWeight.Medium),
    Font("fonts/inter-600.ttf", FontWeight.SemiBold),
    Font("fonts/inter-700.ttf", FontWeight.Bold),
)

/** The pixel face as a label: primary buttons and tabs. */
// same line height as labelLarge, so pixel and Inter buttons are the same height
val PixelLabel: TextStyle get() = TextStyle(fontFamily = Pixel, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

/**
 * Pixel digits for small count badges: the line is exactly as tall as the glyphs and trimmed, so a
 * number sits in the middle of its badge (PixelLabel's taller button line would push it down).
 */
fun pixelCount(size: androidx.compose.ui.unit.TextUnit = 11.sp): TextStyle = PixelLabel.copy(
    fontSize = size, lineHeight = size,
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both),
)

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

/** Block corners: 2dp controls, 3dp cards and panels, 4dp modals and menus. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(3.dp),
    large = RoundedCornerShape(3.dp),
    extraLarge = RoundedCornerShape(4.dp),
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
