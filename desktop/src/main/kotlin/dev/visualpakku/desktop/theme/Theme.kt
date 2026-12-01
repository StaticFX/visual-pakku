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

/*
 * Visual Pakku's design tokens. A calm, dark-first launcher look: layered slate surfaces instead of
 * hard borders (window → panel → card → elevated), one emerald accent, generous spacing, rounded
 * corners from one scale and Inter throughout. Screens take colours, radii, spacing and type from
 * here; nothing else should hardcode them.
 */

@Immutable
data class ExtraColors(
    /** The navigation rail and app header. */
    val sidebar: Color,
    /** Cards and rows that stand on the page. */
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
    /** Edge highlights; transparent in this look (kept for older drawing code). */
    val bevelLight: Color,
    val bevelDark: Color,
    /** Pending (staged, not yet applied) changes. */
    val pending: Color,
    /** Inset fields, checkbox and switch tracks. */
    val slot: Color,
    /** Hairline around inputs and the rare separator. */
    val outlineHard: Color,
    /** Surfaces above the page: modals, menus, tooltips. */
    val elevated: Color,
    /** A pressed or selected card. */
    val cardActive: Color,
    /** The accent at low strength: selection fills, active nav items. */
    val accentSoft: Color,
    /** Dims the page under a modal. */
    val scrim: Color,
    /** Hairline between list rows and sections. */
    val hairline: Color,
)

// -- palette: cool slate, lightest last --
private val Slate950 = Color(0xFF0E1014)
private val Slate900 = Color(0xFF13161B)
private val Slate850 = Color(0xFF181B21)
private val Slate800 = Color(0xFF1D2128)
private val Slate750 = Color(0xFF232832)
private val Slate700 = Color(0xFF2A303B)
private val Slate600 = Color(0xFF363D4A)
private val Text = Color(0xFFE8EAEF)
private val Muted = Color(0xFF9CA3B0)
private val Subtle = Color(0xFF6B7281)
// one accent: emerald. Status hues stay apart from it: amber warns, red errors, gold is planned.
private val Emerald = Color(0xFF3DD68C)
private val Amber = Color(0xFFF2B544)
private val Gold = Color(0xFFE9C84A)
private val Red = Color(0xFFF06A6A)

private val DarkScheme = darkColorScheme(
    primary = Emerald,
    onPrimary = Color(0xFF04230F),
    primaryContainer = Color(0xFF123526),
    onPrimaryContainer = Color(0xFFC3F5DA),
    // no second accent: updates and "new" things use the accent too
    secondary = Emerald,
    onSecondary = Color(0xFF04230F),
    tertiary = Gold,
    background = Slate950,
    onBackground = Text,
    surface = Slate900,
    onSurface = Text,
    surfaceVariant = Slate800,
    onSurfaceVariant = Muted,
    outline = Color(0xFF262B34),
    outlineVariant = Color(0xFF20242C),
    error = Red,
    errorContainer = Color(0xFF3A1C1F),
    onErrorContainer = Color(0xFFFFDAD8),
    inverseSurface = Text,
    inverseOnSurface = Slate950,
    // menus and popups: the elevated surface, no tonal tint
    surfaceContainer = Slate800, surfaceContainerLow = Slate850, surfaceContainerHigh = Slate800, surfaceContainerHighest = Slate750,
    surfaceContainerLowest = Slate950, surfaceBright = Slate750, surfaceDim = Slate950, surfaceTint = Color.Transparent,
)

private val DarkExtras = ExtraColors(
    sidebar = Slate900,
    card = Slate850,
    cardHover = Slate800,
    muted = Muted,
    subtle = Subtle,
    modrinth = Color(0xFF1BD96A),
    curseForge = Color(0xFFF16436),
    github = Color(0xFFC9D1D9),
    // sides carry no hue: client/server are quiet text, "both" (the default) quieter still
    sideClient = Muted,
    sideServer = Muted,
    sideBoth = Subtle,
    warning = Amber,
    bevelLight = Color.Transparent,
    bevelDark = Color.Transparent,
    pending = Gold,
    slot = Color(0xFF111318),
    outlineHard = Slate700,
    elevated = Slate800,
    cardActive = Slate750,
    accentSoft = Emerald.copy(alpha = 0.14f),
    scrim = Color(0xB3080A0D),
    hairline = Color(0xFF20242B),
)

val LocalExtraColors = staticCompositionLocalOf { DarkExtras }

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
    /** Window background as AWT colour, so native window paints never flash white. */
    val windowBackground = java.awt.Color(0x0E, 0x10, 0x14)
}

/** Corner radii: one scale for every surface. */
object Radii {
    /** Tags, badges, checkbox. */
    val xs = 4.dp
    /** Small chips and segmented options. */
    val sm = 6.dp
    /** Buttons, inputs, list rows. */
    val md = 8.dp
    /** Cards and panels. */
    val lg = 12.dp
    /** Modals and hero cards. */
    val xl = 16.dp
    val pill = 999.dp
}

/** Spacing scale (4dp grid). */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    /** Horizontal page padding. */
    val pageH = 32.dp
    /** Vertical page padding. */
    val pageV = 24.dp
}

/** Fixed sizes of the app frame. */
object Dimens {
    val railWidth = 72.dp
    val headerHeight = 56.dp
    val control = 36.dp
}

val Inter = FontFamily(
    Font("fonts/inter-400.ttf", FontWeight.Normal),
    Font("fonts/inter-500.ttf", FontWeight.Medium),
    Font("fonts/inter-600.ttf", FontWeight.SemiBold),
    Font("fonts/inter-700.ttf", FontWeight.Bold),
)

/** The pixel face: only for the wordmark and playful onboarding moments, never for UI text. */
val Pixel = FontFamily(
    Font("fonts/monocraft-regular.ttf", FontWeight.Normal),
    Font("fonts/monocraft-bold.ttf", FontWeight.Bold),
)

/** Label of the strongest button in a view and of tabs: Inter semibold. (The name is historical.) */
val PixelLabel: TextStyle get() = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

/**
 * Digits for small count badges: tabular, the line exactly as tall as the glyphs and trimmed, so a
 * number sits in the middle of its badge.
 */
fun pixelCount(size: androidx.compose.ui.unit.TextUnit = 11.sp): TextStyle = TextStyle(
    fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = size,
    fontFeatureSettings = "tnum",
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both),
)

private fun style(size: Int, weight: FontWeight, line: Int, tracking: Double = 0.0) =
    TextStyle(fontFamily = Inter, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp)

/** Type scale: semibold titles with slight negative tracking, regular body, medium labels. */
private val AppTypography = Typography(
    displayLarge = style(40, FontWeight.Bold, 48, -0.8),
    displayMedium = style(32, FontWeight.Bold, 40, -0.6),
    displaySmall = style(28, FontWeight.SemiBold, 36, -0.5),
    headlineLarge = style(28, FontWeight.SemiBold, 36, -0.5),
    headlineMedium = style(24, FontWeight.SemiBold, 32, -0.4),
    headlineSmall = style(20, FontWeight.SemiBold, 28, -0.3),
    titleLarge = style(17, FontWeight.SemiBold, 24, -0.2),
    titleMedium = style(15, FontWeight.SemiBold, 22, -0.1),
    titleSmall = style(13, FontWeight.SemiBold, 20),
    bodyLarge = style(15, FontWeight.Normal, 23),
    bodyMedium = style(14, FontWeight.Normal, 21),
    bodySmall = style(12, FontWeight.Normal, 17),
    labelLarge = style(13, FontWeight.Medium, 20),
    labelMedium = style(12, FontWeight.Medium, 16),
    labelSmall = style(11, FontWeight.SemiBold, 16, 0.4),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(Radii.xs),
    small = RoundedCornerShape(Radii.md),
    medium = RoundedCornerShape(Radii.md),
    large = RoundedCornerShape(Radii.lg),
    extraLarge = RoundedCornerShape(Radii.xl),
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
