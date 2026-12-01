package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.state.Operations
import dev.visualpakku.desktop.theme.AppTheme

/**
 * Modal: dimmed scrim plus a centered card, always over the whole window, wherever it's composed (a
 * tab, a card, a panel); it sits in a popup at the window's origin, as big as the window. Escape or
 * a click on the scrim dismisses it.
 *
 * It opens as a container transform: the card grows out of whatever was clicked to open it (a row,
 * a card, a button, see [morphSource]) while its content fades in; without such an origin it
 * settles in from a slight zoom. Dismissed by Escape or the scrim, it shrinks back the same way.
 */
@Composable
fun Modal(onDismiss: () -> Unit, width: Dp = 520.dp, content: @Composable ColumnScope.() -> Unit) {
    val atWindowOrigin = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
            ) = androidx.compose.ui.unit.IntOffset.Zero
        }
    }
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(0f, androidx.compose.animation.core.tween(Motion.EXIT, easing = Motion.EmphasizedAccelerate))
                latestDismiss()
            }
        }
    }
    androidx.compose.ui.window.Popup(popupPositionProvider = atWindowOrigin, onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        ModalSurface(progress, dismiss, width, content)
    }
}

@Composable
private fun ModalSurface(
    progress: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    onDismiss: () -> Unit, width: Dp, content: @Composable ColumnScope.() -> Unit,
) {
    val extra = AppTheme.extra
    // what was clicked to open this, in window coordinates (the popup sits at the window's origin)
    val origin = remember { MorphOrigin.take() }
    var target by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    LaunchedEffect(target != null) { if (target != null) progress.animateTo(1f, Motion.morphSpec()) }
    val fill = MaterialTheme.colorScheme.surface
    val density = androidx.compose.ui.platform.LocalDensity.current
    // a block, from the clicked element's near-square corner to a modal's: never rounder than that
    val fromCorner = with(density) { dev.visualpakku.desktop.theme.Radii.md.toPx() }
    val toCorner = with(density) { dev.visualpakku.desktop.theme.Radii.xl.toPx() }
    val shadowDrop = with(density) { dev.visualpakku.desktop.theme.BlockMetrics.dropShadow.toPx() }
    val edgeW = with(density) { dev.visualpakku.desktop.theme.BlockMetrics.outline.toPx() }
    val bevelW = with(density) { dev.visualpakku.desktop.theme.BlockMetrics.bevel.toPx() }
    Box(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(extra.scrim, alpha = progress.value.coerceIn(0f, 1f)) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .onPreviewKeyEvent { if (it.key == Key.Escape) { onDismiss(); true } else false },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(width)
                .onGloballyPositioned { target = it.boundsInWindow() }
                .drawWithContent {
                    val t = target ?: return@drawWithContent
                    val p = progress.value
                    // where the card starts: the clicked element, or itself a little smaller
                    val o = origin ?: androidx.compose.ui.geometry.Rect(
                        t.center.x - t.width * 0.47f, t.center.y - t.height * 0.47f, t.center.x + t.width * 0.47f, t.center.y + t.height * 0.47f)
                    fun lerp(a: Float, b: Float) = a + (b - a) * p
                    val l = lerp(o.left - t.left, 0f); val tp = lerp(o.top - t.top, 0f)
                    val r = lerp(o.right - t.left, size.width); val b = lerp(o.bottom - t.top, size.height)
                    val corner = androidx.compose.ui.geometry.CornerRadius(lerp(fromCorner, toCorner))
                    val alpha = if (origin == null) p.coerceIn(0f, 1f) else (p / 0.12f).coerceIn(0f, 1f)
                    val w = r - l; val h = b - tp
                    // a hard drop shadow, offset down and right (block games have no soft shadows)
                    drawRoundRect(extra.dropShadow, androidx.compose.ui.geometry.Offset(l + shadowDrop, tp + shadowDrop),
                        androidx.compose.ui.geometry.Size(w, h), corner, alpha = alpha)
                    val shape = androidx.compose.ui.graphics.Path().apply {
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(l, tp, r, b, corner))
                    }
                    drawPath(shape, fill, alpha = alpha)
                    clipPath(shape) {
                        // the raised panel's bevel: light top/left, dark bottom/right
                        translate(l, tp) {
                            drawRect(extra.bevelLight, size = androidx.compose.ui.geometry.Size(w, bevelW), alpha = alpha)
                            drawRect(extra.bevelLight, size = androidx.compose.ui.geometry.Size(bevelW, h), alpha = alpha)
                            drawRect(extra.bevelDark, androidx.compose.ui.geometry.Offset(0f, h - bevelW), androidx.compose.ui.geometry.Size(w, bevelW), alpha = alpha)
                            drawRect(extra.bevelDark, androidx.compose.ui.geometry.Offset(w - bevelW, 0f), androidx.compose.ui.geometry.Size(bevelW, h), alpha = alpha)
                        }
                        // the content rides with the card's top-left corner, so its header leads
                        translate(l, tp) { this@drawWithContent.drawContent() }
                    }
                    // the hard 1dp outer edge
                    drawRoundRect(extra.outlineHard, androidx.compose.ui.geometry.Offset(l + edgeW / 2, tp + edgeW / 2),
                        androidx.compose.ui.geometry.Size(w - edgeW, h - edgeW), corner, alpha = alpha,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(edgeW))
                }
                // swallow clicks so they don't reach the scrim
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(
                Modifier.fillMaxWidth()
                    // the content arrives once the card is most of the way there
                    .graphicsLayer { alpha = ((progress.value - 0.6f) / 0.35f).coerceIn(0f, 1f) }
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
            )
        }
    }
}

/** Same as [Modal] (which is always over the whole window now); kept for the places that say so. */
@Composable
fun WindowModal(onDismiss: () -> Unit, width: Dp = 520.dp, content: @Composable ColumnScope.() -> Unit) = Modal(onDismiss, width, content)

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, color = AppTheme.extra.muted)
}

@Composable
fun TextInput(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    enabled: Boolean = true, secret: Boolean = false,
) {
    SearchField(
        value, onValueChange, placeholder, modifier.fillMaxWidth(), enabled = enabled,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}

/** Button-like dropdown. [label] renders an item; [items] may be long, the menu scrolls. */
@Composable
fun <T> Select(
    selected: T?,
    items: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = tr("Select …", "Auswählen …"),
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        // a secondary block with the value and a chevron, like the Filter and Sort buttons
        BlockButton(variant = BlockVariant.Secondary, enabled = enabled && items.isNotEmpty(), onClick = { open = true },
            modifier = Modifier.fillMaxWidth(), horizontalPadding = 12.dp) {
            Text(
                selected?.let(label) ?: placeholder, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected == null || !enabled) AppTheme.extra.subtle else MaterialTheme.colorScheme.onSurface,
            )
            AppIcon(dev.visualpakku.desktop.theme.Icons.ChevronDown, AppTheme.extra.muted, 16.dp)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(label(item)) }, onClick = { open = false; onSelect(item) })
            }
        }
    }
}

/** Row of pill-shaped options, one selected. */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: (T) -> Boolean = { true },
    color: @Composable (T) -> Color = { MaterialTheme.colorScheme.primary },
    compact: Boolean = false,
) {
    // an inset track; the chosen option is a small raised block in it (no colour tint)
    val extra = AppTheme.extra
    Row(
        Modifier.height(if (compact) 28.dp else ControlHeight).slot().padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = option == selected
            val on = enabled(option)
            val chip by androidx.compose.animation.animateColorAsState(if (active) extra.cardActive else Color.Transparent,
                androidx.compose.animation.core.tween(Motion.SHORT))
            Box(
                Modifier.fillMaxHeight()
                    .clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(chip)
                    .then(if (active) Modifier.drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, dev.visualpakku.desktop.theme.BlockMetrics.bevelSmall.toPx()) } else Modifier)
                    .clickable(enabled = on && !active) { onSelect(option) }
                    .padding(horizontal = if (compact) 8.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                    color = when {
                        !on -> extra.subtle.copy(alpha = 0.5f)
                        active -> MaterialTheme.colorScheme.onSurface
                        else -> extra.muted
                    },
                )
            }
        }
    }
}

@Composable
fun sideColor(side: Side): Color = when (side) {
    Side.CLIENT -> AppTheme.extra.sideClient
    Side.SERVER -> AppTheme.extra.sideServer
    Side.BOTH -> AppTheme.extra.sideBoth
}

fun sideLabel(side: Side): String = when (side) {
    Side.CLIENT -> "Client"
    Side.SERVER -> "Server"
    // the same words as the side pill: "Both" alone doesn't say both of what
    Side.BOTH -> tr("Client + server", "Client + Server")
}

/** Floating list of running operations, bottom-right. */
@Composable
fun OperationsIndicator(running: List<Operations.Op>, modifier: Modifier = Modifier) {
    if (running.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        running.takeLast(4).forEach { op ->
            Row(
                Modifier.panel(AppTheme.extra.elevated).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(op.label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
