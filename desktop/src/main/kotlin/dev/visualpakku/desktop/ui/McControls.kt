package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Radii

/*
 * The control kit. These carry the same names as their Material counterparts, so every screen in
 * this package uses them without further changes (package members win over the Material star
 * import). The `colors` parameters are accepted and ignored: the look comes from the theme.
 */

/** A rounded box; filled with the accent and a check when ticked. */
@Composable
fun Checkbox(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.CheckboxColors? = null,
    /** Some but not all of a group: a dash in the box. */
    partial: Boolean = false,
) {
    val extra = AppTheme.extra
    val accent = MaterialTheme.colorScheme.primary
    val on = checked || partial
    val fill by animateColorAsState(when {
        !enabled && on -> extra.cardActive
        checked -> accent
        partial -> accent.copy(alpha = 0.18f)
        else -> Color.Transparent
    }, tween(Motion.SHORT))
    val edge by animateColorAsState(when {
        !enabled -> extra.outlineHard
        on -> accent
        else -> extra.subtle
    }, tween(Motion.SHORT))
    Box(
        modifier.size(28.dp).then(if (onCheckedChange != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onCheckedChange(!checked) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(Radii.xs + 1.dp)
        Box(
            Modifier.size(16.dp).clip(shape).background(fill).border(1.5.dp, edge, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) AppIcon(Icons.Check, if (enabled) MaterialTheme.colorScheme.onPrimary else extra.subtle, 12.dp)
            else if (partial) AppIcon(Icons.Minus, if (enabled) accent else extra.subtle, 12.dp)
        }
    }
}

/** A ring with a dot when selected. */
@Composable
fun RadioButton(
    selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.RadioButtonColors? = null,
) {
    val extra = AppTheme.extra
    val accent = MaterialTheme.colorScheme.primary
    val dot by animateDpAsState(if (selected) 8.dp else 0.dp, Motion.pressSpec())
    Box(
        modifier.size(28.dp).then(if (onClick != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(16.dp).clip(CircleShape)
                .border(1.5.dp, if (!enabled) extra.outlineHard else if (selected) accent else extra.subtle, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(dot).clip(CircleShape).background(if (enabled) accent else extra.subtle))
        }
    }
}

/** A pill track with a round knob; the accent when on. */
@Composable
fun Switch(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") colors: androidx.compose.material3.SwitchColors? = null,
) {
    val extra = AppTheme.extra
    val accent = MaterialTheme.colorScheme.primary
    val x by animateDpAsState(if (checked) 19.dp else 3.dp, spring(dampingRatio = 0.75f, stiffness = 900f))
    val track by animateColorAsState(when {
        !enabled -> extra.cardHover
        checked -> accent
        else -> extra.outlineHard
    }, tween(Motion.SHORT))
    val knob by animateColorAsState(when {
        !enabled -> extra.subtle
        checked -> MaterialTheme.colorScheme.onPrimary
        else -> extra.muted
    }, tween(Motion.SHORT))
    Box(
        modifier.size(width = 38.dp, height = 22.dp).clip(CircleShape).background(track)
            .then(if (onCheckedChange != null && enabled) Modifier.pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onCheckedChange(!checked) } else Modifier),
    ) {
        Box(Modifier.offset(x = x, y = 3.dp).size(16.dp).clip(CircleShape).background(knob))
    }
}

private fun DrawScope.ring(color: Color, width: Float, start: Float, sweep: Float, round: Boolean) {
    val inset = width / 2
    val arc = Size(size.minDimension - width, size.minDimension - width)
    drawArc(color, start, sweep, false, Offset(inset, inset), arc, style = Stroke(width, cap = if (round) StrokeCap.Round else StrokeCap.Butt))
}

/** Loading: an accent arc turning smoothly over a faint ring. */
@Composable
fun CircularProgressIndicator(
    modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.dp,
) {
    val spin = rememberInfiniteTransition()
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    val sweep by spin.animateFloat(50f, 250f, infiniteRepeatable(tween(1100, easing = Motion.Emphasized), RepeatMode.Reverse))
    Canvas(modifier.defaultMinSize(16.dp, 16.dp)) {
        val w = strokeWidth.toPx().coerceAtLeast(1.5f)
        ring(color.copy(alpha = 0.18f), w, 0f, 360f, round = false)
        ring(color, w, angle, sweep, round = true)
    }
}

@Composable
fun CircularProgressIndicator(
    progress: () -> Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.dp,
) {
    Canvas(modifier.defaultMinSize(14.dp, 14.dp)) {
        val w = strokeWidth.toPx().coerceAtLeast(1.5f)
        ring(color.copy(alpha = 0.18f), w, 0f, 360f, round = false)
        ring(color, w, -90f, 360f * progress().coerceIn(0f, 1f), round = true)
    }
}

/** A rounded track with an accent fill. */
@Composable
fun LinearProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(progress().coerceIn(0f, 1f), tween(Motion.MEDIUM, easing = Motion.Emphasized))
    Box(modifier.height(6.dp).clip(CircleShape).background(AppTheme.extra.slot)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
    }
}

/** Indeterminate: an accent segment gliding through the track. */
@Composable
fun LinearProgressIndicator(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val slide = rememberInfiniteTransition()
    val t by slide.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = Motion.Emphasized)))
    Canvas(modifier.height(6.dp).clip(CircleShape).background(AppTheme.extra.slot)) {
        val w = size.width * 0.32f
        val x = (size.width + w) * t - w
        drawRoundRect(color, Offset(x, 0f), Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    }
}

/** A page or section that is loading: the spinner and a line of text, centered in [modifier]. */
@Composable
fun LoadingState(text: String, modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted, textAlign = TextAlign.Center)
        }
    }
}
