package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

/** Shared motion tokens so every animation in the app feels the same. */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val SHORT = 150
    const val MEDIUM = 260
    const val LONG = 360

    /** Forward = deeper into the app (pack -> search), backward = back out. */
    fun <S> AnimatedContentTransitionScope<S>.slide(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        return (slideInHorizontally(tween(LONG, easing = Emphasized)) { it / 6 * dir } + fadeIn(tween(MEDIUM, delayMillis = 60)))
            .togetherWith(slideOutHorizontally(tween(LONG, easing = Emphasized)) { -it / 8 * dir } + fadeOut(tween(SHORT)))
    }

    /** Subtle crossfade for content swaps in place (tabs, packs). */
    fun <S> AnimatedContentTransitionScope<S>.fadeThrough(direction: Int = 0): ContentTransform =
        (fadeIn(tween(MEDIUM, delayMillis = 40)) + slideInHorizontally(tween(MEDIUM, easing = Emphasized)) { it / 24 * direction })
            .togetherWith(fadeOut(tween(SHORT)))

    val dialogEnter = fadeIn(tween(MEDIUM)) + scaleIn(tween(MEDIUM, easing = Emphasized), initialScale = 0.94f)
}

/**
 * Hover feedback for clickable surfaces: slight scale up on hover, down on press, hand cursor.
 * Uses its own interaction source so it can sit next to any clickable.
 */
fun Modifier.hoverScale(hover: Float = 1.015f, press: Float = 0.985f, enabled: Boolean = true): Modifier = composed {
    if (!enabled) return@composed this
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when { pressed -> press; hovered -> hover; else -> 1f },
        spring(dampingRatio = 0.7f, stiffness = 700f),
    )
    this.hoverable(interaction)
        .pointerHoverIcon(PointerIcon.Hand)
        .graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Content column with a readable max width, centered in wide windows. */
fun Modifier.centered(maxWidth: androidx.compose.ui.unit.Dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(androidx.compose.ui.Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()
