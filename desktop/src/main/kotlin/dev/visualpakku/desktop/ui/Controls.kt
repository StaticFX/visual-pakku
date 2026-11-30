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
import androidx.compose.ui.draw.drawBehind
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
    androidx.compose.ui.window.Popup(popupPositionProvider = atWindowOrigin, onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        ModalSurface(onDismiss, width, content)
    }
}

@Composable
private fun ModalSurface(onDismiss: () -> Unit, width: Dp, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .onPreviewKeyEvent { if (it.key == Key.Escape) { onDismiss(); true } else false },
        contentAlignment = Alignment.Center,
    ) {
        val visible = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        androidx.compose.animation.AnimatedVisibility(visibleState = visible, enter = Motion.dialogEnter) {
        // a raised panel with a hard edge, no soft shadow (block games have none)
        Column(
            Modifier.width(width)
                .drawBehind { drawRect(Color.Black.copy(alpha = 0.5f), androidx.compose.ui.geometry.Offset(4.dp.toPx(), 4.dp.toPx()), size) }
                .panel(MaterialTheme.colorScheme.surface, corner = 4.dp)
                // swallow clicks so they don't reach the scrim
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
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
    Row(
        Modifier.height(if (compact) 28.dp else ControlHeight).slot().padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = option == selected
            val on = enabled(option)
            val extra = AppTheme.extra
            Box(
                Modifier.fillMaxHeight()
                    .then(if (active) Modifier.clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A3A3A))
                        .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, 1.dp.toPx()) } else Modifier)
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
    Side.BOTH -> tr("Both", "Beide")
}

/** Floating list of running operations, bottom-right. */
@Composable
fun OperationsIndicator(running: List<Operations.Op>, modifier: Modifier = Modifier) {
    if (running.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        running.takeLast(4).forEach { op ->
            Row(
                Modifier.panel(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(op.label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
