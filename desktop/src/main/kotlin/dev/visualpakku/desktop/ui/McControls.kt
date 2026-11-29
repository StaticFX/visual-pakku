package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.delay

/*
 * The Minecraft-style control kit. These carry the same names as their Material counterparts, so
 * every screen in this package uses them without further changes (package members win over the
 * Material star import). The `colors` parameters are accepted and ignored: the look is fixed.
 */

private val Green = Color(0xFF4F8A32)
private val GreenInk = Color(0xFFF3FCEB)

/** A square slot with a pixel check, like an inventory slot holding a tick. */
@Composable
fun Checkbox(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.CheckboxColors? = null,
    /** Some but not all of a group: a dash in the slot. */
    partial: Boolean = false,
) {
    Box(
        modifier.size(28.dp).then(if (onCheckedChange != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onCheckedChange(!checked) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(16.dp).then(
                if (checked) Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(if (enabled) Green else Color(0xFF3A3A3A))
                    .drawBehind { bevel(Color(0x33FFFFFF), Color(0x66000000), false, 1.dp.toPx()) }
                else Modifier.slot()
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) AppIcon(Icons.Check, if (enabled) GreenInk else AppTheme.extra.subtle, 12.dp)
            else if (partial) AppIcon(Icons.Minus, if (enabled) Green else AppTheme.extra.subtle, 12.dp)
        }
    }
}

/** A square slot with a small square inside when selected: no circles. */
@Composable
fun RadioButton(
    selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.RadioButtonColors? = null,
) {
    Box(
        modifier.size(28.dp).then(if (onClick != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(16.dp).slot(), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(6.dp).background(if (enabled) MaterialTheme.colorScheme.primary else AppTheme.extra.subtle))
        }
    }
}

/** An inset track with a raised block as the knob; green when on. */
@Composable
fun Switch(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.SwitchColors? = null,
) {
    val x by animateDpAsState(if (checked) 18.dp else 2.dp, tween(120))
    Box(
        modifier.size(width = 38.dp, height = 20.dp).slot()
            .then(if (checked) Modifier.background(Color(0xFF24341B)) else Modifier)
            .then(if (onCheckedChange != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onCheckedChange(!checked) } else Modifier),
    ) {
        Box(
            Modifier.offset(x = x, y = 2.dp).size(16.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                .background(if (!enabled) Color(0xFF3A3A3A) else if (checked) Green else Color(0xFF8B8B8B))
                .drawBehind { bevel(Color(0x33FFFFFF), Color(0x66000000), false, 1.dp.toPx()) },
        )
    }
}

/**
 * Loading, the pixel way: the 16x16 loader icon turning in 45° steps (no smooth rotation).
 * [progress] (0..1) shows a small XP bar under it instead.
 */
@Composable
fun CircularProgressIndicator(
    modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary,
    @Suppress("UNUSED_PARAMETER") strokeWidth: Dp = 2.dp,
) {
    var step by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(90); step = (step + 1) % 8 } }
    Box(modifier.defaultMinSize(14.dp, 14.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().rotate(step * 45f), contentAlignment = Alignment.Center) {
            AppIcon(Icons.LoaderCircle, color, 16.dp)
        }
    }
}

@Composable
fun CircularProgressIndicator(
    progress: () -> Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary,
    @Suppress("UNUSED_PARAMETER") strokeWidth: Dp = 2.dp,
) {
    // a tiny square that fills from the bottom, like a block being placed
    Box(modifier.slot(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(progress().coerceIn(0f, 1f)).background(color))
    }
}

/** The XP bar: an inset track, square ends, green fill with a light top line. */
@Composable
fun LinearProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    val p = progress().coerceIn(0f, 1f)
    Box(modifier.height(8.dp).slot()) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(MaterialTheme.colorScheme.primary)
            .drawBehind { drawRect(Color(0xFFA6E07F), Offset.Zero, Size(size.width, 1.dp.toPx())) })
    }
}

/** Indeterminate XP bar: a block of green moving through the track. */
@Composable
fun LinearProgressIndicator(modifier: Modifier = Modifier) {
    var step by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60); step = (step + 1) % 40 } }
    Canvas(modifier.height(8.dp).slot()) {
        val w = size.width * 0.25f
        val x = (size.width + w) * (step / 40f) - w
        drawRect(Color(0xFF7BC74D), Offset(x.coerceAtLeast(0f), 0f), Size((w + minOf(0f, x)).coerceAtLeast(0f), size.height))
    }
}

/** A page or section that is loading: the pixel spinner and a line of text, centered in [modifier]. */
@Composable
fun LoadingState(text: String, modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted, textAlign = TextAlign.Center)
        }
    }
}
