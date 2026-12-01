package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.layout
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.absoluteValue

/** Earthy hues (dirt, sand, moss, clay): no purple or blue tiles in the lists. */
private val AvatarHues = floatArrayOf(12f, 28f, 40f, 55f, 85f, 110f, 140f, 165f)

/** Placeholder icon: rounded tile with initials and a color derived from the name. */
@Composable
fun InitialsAvatar(name: String, size: Dp = 40.dp, corner: Dp = 10.dp) {
    val hue = AvatarHues[name.hashCode().absoluteValue % AvatarHues.size]
    val bg = Color.hsl(hue, 0.28f, 0.25f)
    val fg = Color.hsl(hue, 0.40f, 0.80f)
    val initials = name.split(' ', '-', '_').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(minOf(corner, 4.dp))).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, color = fg, fontFamily = dev.visualpakku.desktop.theme.Pixel, fontSize = (size.value * 0.36f).sp)
    }
}

/** A small tag like an item label: square, neutral unless it carries a real state color. */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    val shape = RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)
    Box(
        modifier
            .clip(shape)
            .background(color.copy(alpha = if (filled) 0.20f else 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun platformColor(platform: Platform): Color = when (platform) {
    Platform.MODRINTH -> AppTheme.extra.modrinth
    Platform.CURSEFORGE -> AppTheme.extra.curseForge
    Platform.GITHUB -> AppTheme.extra.github
}

@Composable
fun PlatformBadge(platform: Platform) {
    Row(
        Modifier.clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(platformColor(platform).copy(alpha = 0.10f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PixelIcon(PixelIcons.of(platform), 12.dp, color = platformColor(platform))
        Text(platform.displayName, color = platformColor(platform), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun originColor(origin: dev.visualpakku.core.model.Origin): Color = when (origin) {
    dev.visualpakku.core.model.Origin.MODRINTH -> AppTheme.extra.modrinth
    dev.visualpakku.core.model.Origin.CURSEFORGE -> AppTheme.extra.curseForge
    dev.visualpakku.core.model.Origin.GITHUB -> MaterialTheme.colorScheme.onSurface
    dev.visualpakku.core.model.Origin.BROWSER_DOWNLOAD -> AppTheme.extra.warning
    dev.visualpakku.core.model.Origin.LOCAL_FILE -> AppTheme.extra.muted
    dev.visualpakku.core.model.Origin.PACK_CONFIG -> AppTheme.extra.subtle
}

fun originLabel(origin: dev.visualpakku.core.model.Origin): String = when (origin) {
    dev.visualpakku.core.model.Origin.MODRINTH -> "Modrinth"
    dev.visualpakku.core.model.Origin.CURSEFORGE -> "CurseForge"
    dev.visualpakku.core.model.Origin.GITHUB -> "GitHub"
    dev.visualpakku.core.model.Origin.BROWSER_DOWNLOAD -> tr("CurseForge · browser", "CurseForge · Browser")
    dev.visualpakku.core.model.Origin.LOCAL_FILE -> tr("Local file", "Lokale Datei")
    dev.visualpakku.core.model.Origin.PACK_CONFIG -> tr("Config", "Config")
}

private fun originHelp(origin: dev.visualpakku.core.model.Origin): String = when (origin) {
    dev.visualpakku.core.model.Origin.MODRINTH -> tr("Downloaded from Modrinth", "Wird von Modrinth geladen")
    dev.visualpakku.core.model.Origin.CURSEFORGE -> tr("Downloaded from CurseForge", "Wird von CurseForge geladen")
    dev.visualpakku.core.model.Origin.GITHUB -> tr("Downloaded from a GitHub release", "Wird aus einem GitHub-Release geladen")
    dev.visualpakku.core.model.Origin.BROWSER_DOWNLOAD -> tr("CurseForge file whose author blocks other apps: downloaded by you in the browser", "CurseForge-Datei, deren Autor andere Apps sperrt: von dir im Browser geladen")
    dev.visualpakku.core.model.Origin.LOCAL_FILE -> tr("A file stored in the pack itself", "Eine Datei, die im Pack selbst liegt")
    dev.visualpakku.core.model.Origin.PACK_CONFIG -> tr("Config or other file that comes with the pack", "Config oder andere Datei, die mit dem Pack kommt")
}

/** Where a file comes from (Modrinth, CurseForge, local, …). Same look everywhere mods are listed. */
@Composable
fun OriginBadge(origin: dev.visualpakku.core.model.Origin) {
    val color = originColor(origin)
    WithTooltip(originHelp(origin)) {
        Row(
            Modifier.clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(color.copy(alpha = 0.10f)).padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when (origin) {
                dev.visualpakku.core.model.Origin.MODRINTH -> PixelIcon(PixelIcons.Modrinth, 12.dp, color = color)
                dev.visualpakku.core.model.Origin.CURSEFORGE, dev.visualpakku.core.model.Origin.BROWSER_DOWNLOAD -> PixelIcon(PixelIcons.CurseForge, 12.dp, color = color)
                dev.visualpakku.core.model.Origin.GITHUB -> PixelIcon(PixelIcons.GitHub, 12.dp, color = color)
                else -> Box(Modifier.size(6.dp).clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.xs)).background(color))
            }
            Text(originLabel(origin), color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
fun OriginBadges(origins: List<dev.visualpakku.core.model.Origin>) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        origins.distinct().forEach { OriginBadge(it) }
    }
}

@Composable
fun SideChip(side: Side?) {
    val extra = AppTheme.extra
    when (side) {
        Side.CLIENT -> Pill("Client", extra.sideClient, filled = true)
        Side.SERVER -> Pill("Server", extra.sideServer, filled = true)
        Side.BOTH -> Pill(tr("Client + server", "Client + Server"), extra.sideBoth)
        null -> WithTooltip(tr("The mod page doesn't say client or server, so it also goes into the server pack.", "Die Mod-Seite sagt nicht, ob Client oder Server, deshalb kommt der Mod auch ins Server-Pack.")) {
            Pill(tr("Side unknown", "Seite unbekannt"), extra.warning)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WithTooltip(text: String,
                /** A label rather than an explanation (the rail's places): set in the pixel face. */
                label: Boolean = false,
                content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            // a dark slab with a hard edge, like the game's item tooltips (without the purple)
            Box(
                Modifier.border(1.dp, AppTheme.extra.hairline, RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm))
                    .background(AppTheme.extra.slot.copy(alpha = 0.95f)).padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(text, Modifier.widthIn(max = 320.dp), style = if (label) dev.visualpakku.desktop.theme.PixelLabel else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        },
        delayMillis = 400,
        // the rail's labels sit beside their tile, never under the pointer: a tooltip that lands on
        // the cursor (at the window's bottom edge there's no room below it) takes the hover and the click
        tooltipPlacement = if (label) TooltipPlacement.ComponentRect(Alignment.CenterEnd, Alignment.CenterEnd, DpOffset(6.dp, 0.dp))
            else TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 16.dp)),
    ) { content() }
}

@Composable
fun CenteredMessage(
    title: String,
    body: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    action: @Composable (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) {
                Box(
                    Modifier.padding(bottom = 6.dp).size(56.dp).slot(),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(icon, MaterialTheme.colorScheme.primary, 26.dp) }
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
            if (action != null) Box(Modifier.padding(top = 8.dp)) { action() }
        }
    }
}

/** Compact single-line search field (Material's OutlinedTextField is too tall for toolbars). */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val extra = AppTheme.extra
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // our own text state, so a field that is created anew (and refocused) has its caret at the end
    var field by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))) }
    if (field.text != value) field = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))
    BasicTextField(
        value = field,
        onValueChange = { field = it; if (it.text != value) onValueChange(it.text) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = visualTransformation,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = if (enabled) MaterialTheme.colorScheme.onSurface else extra.subtle,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier,
        interactionSource = interaction,
        decorationBox = { inner ->
            Box(
                // Same height as BlockButton, so fields and buttons line up in toolbars. An inset slot
                // like Minecraft's chat box; white edge while typing.
                Modifier.height(ControlHeight).slot(focused).padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (leadingIcon != null) {
                        AppIcon(leadingIcon, extra.subtle, 15.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
                        inner()
                    }
                }
            }
        },
    )
}

/** Lucide icon in the current content color (or [tint]). */
@Composable
fun AppIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color = androidx.compose.material3.LocalContentColor.current, size: Dp = 16.dp) {
    // every icon in the Minecraft look: the vector rasterized onto a 16x16 grid, drawn as square pixels
    val mask = pixelMask(icon)
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val n = PIXEL_GRID
        val cell = this.size.width / n
        for (y in 0 until n) for (x in 0 until n) if (mask[y * n + x]) {
            val l = kotlin.math.round(x * cell); val t = kotlin.math.round(y * cell)
            val r = kotlin.math.round((x + 1) * cell); val b = kotlin.math.round((y + 1) * cell)
            drawRect(tint, androidx.compose.ui.geometry.Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t))
        }
    }
}

private const val PIXEL_GRID = 16
private val pixelMasks = java.util.concurrent.ConcurrentHashMap<String, BooleanArray>()

/** [icon] drawn at 4x supersampling, then each 4x4 block becomes one pixel when enough of it is covered. */
@Composable
private fun pixelMask(icon: androidx.compose.ui.graphics.vector.ImageVector): BooleanArray {
    pixelMasks[icon.name]?.let { return it }
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    return androidx.compose.runtime.remember(icon.name) {
        val ss = 4
        val big = PIXEL_GRID * ss
        val bmp = androidx.compose.ui.graphics.ImageBitmap(big, big)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(bmp), androidx.compose.ui.geometry.Size(big.toFloat(), big.toFloat()),
        ) { with(painter) { draw(this@draw.size, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White)) } }
        val px = IntArray(big * big)
        bmp.readPixels(px)
        BooleanArray(PIXEL_GRID * PIXEL_GRID) { i ->
            val cx = i % PIXEL_GRID; val cy = i / PIXEL_GRID
            var cov = 0f
            for (dy in 0 until ss) for (dx in 0 until ss) cov += ((px[(cy * ss + dy) * big + cx * ss + dx] ushr 24) and 0xFF) / 255f
            cov / (ss * ss) >= 0.32f
        }.also { pixelMasks[icon.name] = it }
    }
}

/** Small square icon button with tooltip. */
@Composable
fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tooltip: String,
    tint: Color = AppTheme.extra.muted,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by androidx.compose.animation.animateColorAsState(
        if (hovered && enabled) AppTheme.extra.cardHover else Color.Transparent, androidx.compose.animation.core.tween(Motion.SHORT))
    WithTooltip(tooltip) {
        Box(
            // a dialog it opens grows out of it
            modifier.morphSource().size(32.dp).clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.md)).background(bg)
                .hoverable(interaction, enabled)
                .then(if (enabled) Modifier.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand) else Modifier)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, if (enabled) tint else tint.copy(alpha = 0.35f), 17.dp) }
    }
}

/** Warning line with icon. */
@Composable
fun WarningText(text: String, color: Color = AppTheme.extra.warning, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 1.dp)) { AppIcon(dev.visualpakku.desktop.theme.Icons.TriangleAlert, color, 14.dp) }
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

/** Button content: icon + label. */
@Composable
fun IconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    AppIcon(icon, size = 16.dp)
    Spacer(Modifier.width(8.dp))
    // button labels never wrap: a squeezed button grows a line, not a tower
    Text(label, maxLines = 1, softWrap = false)
}

/** Back link used at the top of full-area screens. */
@Composable
// keeps its trailing gap: headers put the screen title right after it
fun BackLink(label: String, onClick: () -> Unit) =
    TextLink(label, onClick, dev.visualpakku.desktop.theme.Icons.ArrowLeft, Modifier.padding(end = 12.dp))

/**
 * The top line of a full-area screen: "← pack  Title  [context] ……… [actions]". One fixed height,
 * and every piece with text sits on the same baseline: the pixel title, the Inter link, chips and
 * buttons. Centering alone doesn't do it, the pixel font's glyphs sit lower in their box than Inter's.
 * Put `Modifier.alignByBaseline()` on what [context] and [actions] add (chips and buttons included:
 * they pass their label's baseline up); pieces without text (icons, dots) stay centred.
 */
@Composable
fun ScreenHeader(
    backLabel: String, onBack: () -> Unit, title: String,
    context: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextLink(backLabel, onBack, dev.visualpakku.desktop.theme.Icons.ArrowLeft, Modifier.alignByBaseline())
        // a carved groove between the way back and where you are
        Box(Modifier.padding(horizontal = 4.dp).width(2.dp).height(20.dp).background(AppTheme.extra.bevelDark))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.alignByBaseline())
        context()
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/**
 * A plain text link: green, no rounded highlight, underlined while pointed at, optional leading
 * icon. No leading inset, so it lines up with the content around it. One style for every link.
 */
@Composable
fun TextLink(
    label: String, onClick: () -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (enabled) color else AppTheme.extra.subtle
    Row(
        modifier.height(36.dp).hoverable(interaction, enabled)
            .then(if (enabled) Modifier.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { AppIcon(icon, tint, 16.dp); Spacer(Modifier.width(8.dp)) }
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            textDecoration = if (hovered && enabled) androidx.compose.ui.text.style.TextDecoration.Underline else null)
    }
}

/**
 * A number in the pixel font, optically centred: the font keeps a pixel of spacing on the right of
 * every glyph (and "1" is drawn left of its cell), so centred boxes looked off. Nudged right by that,
 * snapped to whole pixels so the glyphs stay crisp.
 */
@Composable
fun PixelCount(text: String, color: Color, size: androidx.compose.ui.unit.TextUnit = 11.sp, modifier: Modifier = Modifier) {
    val nudge = size.value * (if (text.endsWith("1")) 0.08f else 0.055f)
    Text(text, modifier.layout { m, c -> val pl = m.measure(c); layout(pl.width, pl.height) { pl.place(kotlin.math.round(nudge * density).toInt(), 0) } },
        style = dev.visualpakku.desktop.theme.pixelCount(size), color = color)
}
