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
 * Visual Pakku's design tokens, in its own "subtle Minecraft" look: neutral deepslate greys, grass
 * green as the one accent, ore colours for status, bevelled blocks with a hard 1dp edge, inset
 * "slots" for inputs, near-square corners, and a pixel face (Monocraft) only for page and pack
 * titles (and the wordmark): one loud face, used rarely, so it leads. Everything else is Inter. No Mojang assets. Screens take colours, radii, spacing,
 * block metrics and type from here; nothing else should hardcode them.
 */

@Immutable
data class ExtraColors(
    /** The navigation rail and app header. */
    val sidebar: Color,
    /** Blocks and cards that stand on the page. */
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
    /** Top/left and bottom/right edges of bevelled blocks (swapped while a block is pressed in). */
    val bevelLight: Color,
    val bevelDark: Color,
    /** Pending (staged, not yet applied) changes. */
    val pending: Color,
    /** The modpack a pack is based on, and everything that came from it (amethyst). */
    val base: Color,
    /** Inset fields, checkbox/switch tracks: like Minecraft's chat and anvil boxes. */
    val slot: Color,
    /** A slot's 1dp edge, at rest and while focused (white-ish, like the game's text field). */
    val slotEdge: Color,
    val slotEdgeFocused: Color,
    /** The 1dp outer edge of blocks and panels. */
    val outlineHard: Color,
    /** Surfaces above the page: modals, menus, tooltips. */
    val elevated: Color,
    /** A pressed or selected block (the chosen segment, an active rail place). */
    val cardActive: Color,
    /** The accent at low strength: selection fills, the "Continue" block. */
    val accentSoft: Color,
    /** Dims the page under a modal. */
    val scrim: Color,
    /** Hairline between list rows and sections. */
    val hairline: Color,
    /** The hard, unblurred drop shadow under modals and menus (block games have no soft shadows). */
    val dropShadow: Color,
    /** Block button fills and their ink. */
    val blockPrimary: Color,
    val onBlockPrimary: Color,
    val blockSecondary: Color,
    val blockDanger: Color,
    val onBlockDanger: Color,
    val blockWarning: Color,
    val onBlockWarning: Color,
    val blockDisabled: Color,
)

// Neutral deepslate / stone greys (no blue tint, so the grass green doesn't look acidic)
private val Deep0 = Color(0xFF151515)
private val Deep1 = Color(0xFF1C1C1C)
private val Deep2 = Color(0xFF242424)
private val Deep3 = Color(0xFF2E2E2E)
private val Deep4 = Color(0xFF3A3A3A)
private val Line = Color(0xFF3A3A3A)
private val Slot = Color(0xFF0F0F0F)
private val Text = Color(0xFFE8E6E1)
private val Muted = Color(0xFFA8A59C)
// lightest grey that still reads at 4.5:1 on cards (Deep2)
private val Subtle = Color(0xFF908E86)
// Status: green does/ok, amber warns, red errors, gold is only for planned changes
private val Grass = Color(0xFF7BC74D)
// dark enough that the button's light text reads at 4.5:1
private val GrassBlock = Color(0xFF40752A)
private val Amber = Color(0xFFE0A93B)
private val Gold = Color(0xFFE8C547)
// light enough to read at 4.5:1 on hovered rows (Deep3)
private val Redstone = Color(0xFFEA756E)

private val DarkScheme = darkColorScheme(
    primary = Grass,
    onPrimary = Color(0xFF13200B),
    primaryContainer = Color(0xFF24341B),
    onPrimaryContainer = Color(0xFFD5F2C2),
    // no second accent: updates and "new" things are green too
    secondary = Grass,
    onSecondary = Color(0xFF13200B),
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
    base = Color(0xFFB08CE8),
    slot = Slot,
    // 3:1 against the slot and the page, so a field's edge is visible
    slotEdge = Color(0xFF6B6B6B),
    slotEdgeFocused = Color(0xFFBFBFBF),
    outlineHard = Color(0x99000000),
    elevated = Deep1,
    cardActive = Deep4,
    accentSoft = Color(0x9924341B),
    scrim = Color(0x99000000),
    hairline = Line,
    dropShadow = Color(0x80000000),
    blockPrimary = GrassBlock,
    onBlockPrimary = Color(0xFFF3FCEB),
    blockSecondary = Deep3,
    blockDanger = Color(0xFF9E322C),
    onBlockDanger = Color(0xFFFFEEEC),
    blockWarning = Color(0xFFC48A1C),
    onBlockWarning = Color(0xFF1E1400),
    blockDisabled = Color(0xFF262626),
)

val LocalExtraColors = staticCompositionLocalOf { DarkExtras }

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
    /** Window background as AWT colour, so native window paints never flash white. */
    val windowBackground = java.awt.Color(0x15, 0x15, 0x15)
}

/** Corner radii: blocks are square or nearly so. Nothing in the app is rounder than [xl]. */
object Radii {
    /** Dots, markers, tiny swatches: square. */
    val none = 0.dp
    /** Tags, badges, checkbox, chips, segmented options. */
    val xs = 1.dp
    val sm = 2.dp
    /** Buttons, inputs, list rows, rail tiles. */
    val md = 2.dp
    /** Cards and panels. */
    val lg = 3.dp
    /** Modals, menus and hero cards. */
    val xl = 4.dp
}

/** How blocks are built: the bevel's width, the hard outer edge, and how far a pressed block sinks. */
object BlockMetrics {
    val bevel = 2.dp
    /** The thinner bevel of small blocks (segment chips, the switch knob, tabs). */
    val bevelSmall = 1.dp
    val outline = 1.dp
    /** A block pressed in moves down by this much while its bevel inverts. */
    val pressSink = 1.dp
    /** The hard drop shadow's offset under modals and floating panels. */
    val dropShadow = 4.dp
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

/** Pixel font for page and pack titles only (via the headline and display styles). */
val Pixel = FontFamily(
    Font("fonts/monocraft-regular.ttf", FontWeight.Normal),
    Font("fonts/monocraft-bold.ttf", FontWeight.Bold),
)

/**
 * The label of primary buttons, tabs and breadcrumbs. It used to be the pixel face; now it's Inter
 * semibold, so the pixel face stays for titles and leads there. (Name kept: it's used everywhere.)
 */
// same line height as labelLarge, so every button is the same height
val PixelLabel: TextStyle get() = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

/** Section headers ("All packs", "Updates available"): small, semibold, quiet. */
val PixelSection: TextStyle get() = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp)

/**
 * Digits for small count badges: the line is exactly as tall as the glyphs and trimmed, so a
 * number sits in the middle of its badge.
 */
fun pixelCount(size: androidx.compose.ui.unit.TextUnit = 11.sp): TextStyle = PixelLabel.copy(
    fontSize = size, lineHeight = size,
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both),
)

private fun TextStyle.inter() = copy(fontFamily = Inter)
private fun TextStyle.pixel(size: Int) = copy(fontFamily = Pixel, fontWeight = FontWeight.Normal, fontSize = size.sp, letterSpacing = 0.sp)

/** Pixel headings and large titles; Inter for everything people read in bulk. */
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
    extraSmall = RoundedCornerShape(Radii.sm),
    small = RoundedCornerShape(Radii.md),
    medium = RoundedCornerShape(Radii.lg),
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
