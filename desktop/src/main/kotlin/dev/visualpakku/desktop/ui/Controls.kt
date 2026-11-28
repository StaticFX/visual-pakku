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

/** In-window modal: dimmed scrim plus a centered card. Escape or a click on the scrim dismisses it. */
@Composable
fun Modal(onDismiss: () -> Unit, width: Dp = 520.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .onPreviewKeyEvent { if (it.key == Key.Escape) { onDismiss(); true } else false },
        contentAlignment = Alignment.Center,
    ) {
        val visible = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        androidx.compose.animation.AnimatedVisibility(visibleState = visible, enter = Motion.dialogEnter) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 16.dp,
            modifier = Modifier.width(width)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                // swallow clicks so they don't reach the scrim
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
        }
    }
}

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
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AppTheme.extra.card)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .clickable(enabled = enabled && items.isNotEmpty()) { open = true }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
    Row(
        // outline keeps the track visible on page backgrounds too, not just inside cards
        Modifier.clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(9.dp)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            val on = enabled(option)
            val c = color(option)
            val bg by androidx.compose.animation.animateColorAsState(
                if (active) c.copy(alpha = 0.22f) else Color.Transparent, androidx.compose.animation.core.tween(Motion.SHORT),
            )
            Box(
                Modifier.clip(RoundedCornerShape(7.dp))
                    .background(bg)
                    .clickable(enabled = on && !active) { onSelect(option) }
                    .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 3.dp else 6.dp),
            ) {
                Text(
                    label(option),
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                    color = when {
                        !on -> AppTheme.extra.subtle.copy(alpha = 0.5f)
                        active -> c
                        else -> AppTheme.extra.muted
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
                Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(op.label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
