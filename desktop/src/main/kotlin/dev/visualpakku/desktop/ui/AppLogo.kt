package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.pointerHoverIcon
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * The app's logo: our own isometric pixel grass block. Used by the intro animation, the top bar,
 * and (via tools/icons/make_icons.py, which reads the grid below) the window and installer icons.
 */
object AppLogo {
    // BEGIN GRID (tools/icons/make_icons.py reads these rows; keep the markers)
    val rows = listOf(
    ".......TT.......",
    ".....TTTtTT.....",
    "...tTtTTTTTTT...",
    ".TtTTtTTtTttTTT.",
    "GTtTTTTtTtTtTTtg",
    "GGGtTTTtTtTtTggg",
    "GGGGGTtTTTtggggg",
    "DGGGGGGTTggggggg",
    "DDDDGGGGggggggdd",
    "DDDDEDGGggggeedd",
    "DDDDDEDGgdeddded",
    "DDDDDDDDdeeddede",
    ".DDDDDDDdddeddd.",
    "...DDDEDdddee...",
    ".....DDDdee.....",
    ".......Dd.......",
)
    // END GRID

    val palette = mapOf(
        'T' to Color(0xFF7BC74D), 't' to Color(0xFF96D66C), 'G' to Color(0xFF62AA3C), 'g' to Color(0xFF4A872D),
        'D' to Color(0xFF866043), 'E' to Color(0xFF6E4E36), 'd' to Color(0xFF684A34), 'e' to Color(0xFF563D2B),
    )
}

/**
 * Where a click on the logo goes: the library. Wherever the logo shows, it leads home; null (the
 * first-run guide, before there is a home) leaves it a plain picture.
 */
val LocalGoHome = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The logo at [size], snapped to whole pixels so it stays crisp. Clicking it goes home ([LocalGoHome]).
 * Where it's clickable it's alive: pointing at it lifts the block a little and a sheen runs across
 * its pixels; pressing squashes it, and letting go springs it back while a few grass and dirt bits
 * pop off and fall, like a block being hit in the game.
 */
@Composable
fun AppLogoIcon(size: Dp, modifier: Modifier = Modifier) {
    val goHome = LocalGoHome.current
    if (goHome == null) { LogoPixels(modifier.size(size)); return }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val lift by animateFloatAsState(if (hovered) 1f else 0f,
        spring(dampingRatio = 0.5f, stiffness = 500f))
    val squash = remember { Animatable(0f) }
    val sheen = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    var bursts by remember { mutableIntStateOf(0) }
    LaunchedEffect(hovered) {
        if (hovered) { sheen.snapTo(0f); sheen.animateTo(1f, tween(650, easing = LinearEasing)) }
    }
    LaunchedEffect(pressed) {
        if (pressed) squash.animateTo(1f, tween(90))
        else squash.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = 700f))
    }
    LaunchedEffect(bursts) {
        if (bursts > 0) { burst.snapTo(0f); burst.animateTo(1f, tween(600, easing = LinearEasing)) }
    }
    Box(
        modifier.size(size)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = S.library) { bursts++; goHome() },
    ) {
        LogoPixels(
            Modifier.matchParentSize().graphicsLayer {
                // a hop up on hover; pressed it squashes onto its base, released it springs past and settles
                translationY = -lift * this.size.height * 0.08f + squash.value * this.size.height * 0.06f
                scaleX = 1f + 0.10f * squash.value
                scaleY = 1f - 0.14f * squash.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
            sheen = sheen.value,
        )
        // bits that pop off on a click: squares in the block's colours, thrown up and out, then falling
        Canvas(Modifier.matchParentSize()) {
            val t = burst.value
            if (t >= 1f || bursts == 0) return@Canvas
            val px = max(1f, floor(this.size.width / 16f)) * 2f
            val colors = listOf(AppLogo.palette.getValue('T'), AppLogo.palette.getValue('t'), AppLogo.palette.getValue('D'), AppLogo.palette.getValue('G'))
            val w = this.size.width
            for (i in 0 until 9) {
                // the same spread every time, turned a bit per click
                val a = Math.toRadians(-160.0 + i * 17.5 + (bursts % 3) * 6.0)
                val speed = w * (1.4f + (i % 3) * 0.35f)
                val x = center.x + (cos(a) * speed * t).toFloat()
                val y = center.y * 0.5f + (sin(a) * speed * t).toFloat() + w * 3f * t * t
                val sx = floor(x / px) * px; val sy = floor(y / px) * px
                drawRect(colors[i % colors.size].copy(alpha = 1f - t * t), Offset(sx, sy), Size(px, px))
            }
        }
    }
}

/** The pixels themselves; [sheen] 0→1 runs a light diagonal band across them (1 = none). */
@Composable
private fun LogoPixels(modifier: Modifier, sheen: Float = 1f) {
    Canvas(modifier) {
        val px = max(1f, floor(this.size.width / 16f))
        val off = floor((this.size.width - px * 16) / 2)
        // the band's position along x + y (0..30), moving from top-left to bottom-right
        val band = -4f + sheen * 38f
        AppLogo.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                AppLogo.palette[c]?.let { color ->
                    val d = abs((x + y) - band)
                    val lit = if (sheen < 1f && d < 2.5f) (1f - d / 2.5f) * 0.45f else 0f
                    drawRect(lerp(color, Color.White, lit), Offset(off + x * px, off + y * px), Size(px, px))
                }
            }
        }
    }
}

/** Draws the logo in its colors into a canvas (for animations). */
fun DrawScope.drawAppLogo(topLeft: Offset, size: Float, alpha: Float = 1f) {
    val px = size / 16f
    AppLogo.rows.forEachIndexed { y, row ->
        row.forEachIndexed { x, c -> AppLogo.palette[c]?.let { drawRect(it.copy(alpha = alpha), Offset(topLeft.x + x * px, topLeft.y + y * px), Size(px + 0.5f, px + 0.5f)) } }
    }
}
