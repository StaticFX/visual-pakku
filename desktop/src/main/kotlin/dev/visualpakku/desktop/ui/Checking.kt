package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.sin

/*
 * The one animation for "checking": a magnifying glass going over something in a slow figure of
 * eight, in whole-pixel steps, like someone looking closely. Used wherever Visual Pakku checks,
 * compares or looks something up (updates, conflicts, instances, sources, launchers, logins).
 * Plain loading keeps the spinner; work with a known amount keeps the progress bar.
 */

/** Where the glass is: a figure of eight, [w] wide and [h] high, snapped to [step]. */
@Composable
private fun rememberFigureEight(w: Float, h: Float, step: Float, periodMs: Int): Pair<Dp, Dp> {
    val t = rememberInfiniteTransition()
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(periodMs, easing = LinearEasing)))
    fun snap(v: Float) = (v / step).toInt() * step
    return snap(sin(phase) * w / 2f).dp to snap(sin(phase * 2) * h / 2f).dp
}

/** Small, for a button or a status line: the glass alone, wandering in its box. */
@Composable
fun CheckingIndicator(size: Dp = 16.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val (x, y) = rememberFigureEight(size.value * 0.25f, size.value * 0.15f, 1f, 1600)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.offset(x, y)) { AppIcon(Icons.Search, color, size * 0.8f) }
    }
}

/** A small indicator and a line of text, e.g. "Looking on Modrinth …". */
@Composable
fun CheckingLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CheckingIndicator(14.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

/**
 * Large, for a page or section that is checking: [subject] (what's being looked at; a block by
 * default) in a slot, the glass going over it, and [text] below. Centered in [modifier].
 */
@Composable
fun CheckingState(text: String, modifier: Modifier = Modifier.fillMaxSize(), compact: Boolean = false, subject: (@Composable () -> Unit)? = null) {
    val slot = if (compact) 64.dp else 128.dp
    val glass = if (compact) 40.dp else 80.dp
    val (x, y) = rememberFigureEight(if (compact) 18f else 34f, if (compact) 8f else 16f, 2f, 2400)
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp)) {
            Box(Modifier.size(if (compact) 110.dp else 220.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(slot).slot(), contentAlignment = Alignment.Center) {
                    subject?.invoke() ?: AppIcon(Icons.Package, AppTheme.extra.muted, slot * 0.5f)
                }
                // the lens shows what's under it a bit lighter; a hard pixel shadow under the glass
                Box(Modifier.offset(x = x + glass * 0.22f, y = y + glass * 0.15f).size(glass), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(glass / 2).offset(x = -glass / 10, y = -glass / 10).background(Color.White.copy(alpha = 0.12f)))
                    Box(Modifier.offset(x = glass / 20, y = glass / 20)) { AppIcon(Icons.Search, Color.Black.copy(alpha = 0.7f), glass) }
                    AppIcon(Icons.Search, MaterialTheme.colorScheme.onSurface, glass)
                }
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted, textAlign = TextAlign.Center)
        }
    }
}
