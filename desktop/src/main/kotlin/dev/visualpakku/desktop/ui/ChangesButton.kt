package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The "Changes" button. With pending changes it shines (a light sweep every few seconds);
 * when something is added the pickaxe swings, the counter bounces and a "+1" floats up.
 */
@Composable
fun ChangesButton(count: Int, onClick: () -> Unit) {
    val extra = AppTheme.extra

    // -- shine sweep while there is something to apply: 0.9 s of light, then a real pause. The pause is a
    // delay, not a held keyframe, so the window doesn't redraw 60 times a second for a button at rest --
    val shine = remember { Animatable(1.6f) }
    LaunchedEffect(count > 0) {
        if (count <= 0) return@LaunchedEffect
        while (true) {
            shine.snapTo(-0.6f)
            shine.animateTo(1.6f, tween(900, easing = FastOutSlowInEasing))
            kotlinx.coroutines.delay(2300)
        }
    }

    // -- reaction when the count goes up --
    val badgeScale = remember { Animatable(1f) }
    val swing = remember { Animatable(0f) }
    val plusOne = remember { Animatable(1f) }
    var lastCount by remember { mutableStateOf(count) }
    var delta by remember { mutableStateOf(0) }
    LaunchedEffect(count) {
        if (count > lastCount) {
            delta = count - lastCount
            plusOne.snapTo(0f)
            kotlinx.coroutines.coroutineScope {
                launch { badgeScale.snapTo(1.15f); badgeScale.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f)) }
                launch { swing.snapTo(-35f); swing.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = 400f)) }
                launch { plusOne.animateTo(1f, tween(900, easing = LinearEasing)) }
            }
        }
        lastCount = count
    }

    Box {
        BlockButton(
            onClick = onClick,
            variant = if (count > 0) BlockVariant.Primary else BlockVariant.Secondary,
            modifier = Modifier.drawWithContent {
                drawContent()
                if (count > 0) {
                    val x = size.width * shine.value // read while drawing: the sweep redraws, it doesn't recompose
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent),
                            start = Offset(x - size.height, 0f), end = Offset(x + size.height, size.height),
                        ),
                    )
                }
            },
        ) {
            Box(Modifier.graphicsLayer { rotationZ = swing.value }) { AppIcon(Icons.Pickaxe, size = 16.dp) }
            Spacer(Modifier.width(8.dp))
            Text(S.planned)
            if (count > 0) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.graphicsLayer { scaleX = badgeScale.value; scaleY = badgeScale.value }
                        .clip(RoundedCornerShape(3.dp)).background(extra.pending).padding(horizontal = 6.dp, vertical = 1.dp),
                ) { Text("$count", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge) }
            }
        }
        // floating "+N"
        if (plusOne.value < 1f) {
            Text(
                "+$delta",
                style = MaterialTheme.typography.labelLarge,
                color = extra.pending,
                modifier = Modifier.align(Alignment.TopEnd)
                    // starts above the button so it never crosses the border
                    .offset { IntOffset(0, (-26 - plusOne.value * 18).dp.toPx().roundToInt()) }
                    .graphicsLayer { alpha = 1f - plusOne.value },
            )
        }
    }
}
