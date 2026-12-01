@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing as LinearOutSlowIn
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize

/**
 * Shared motion tokens, so every animation in the app feels the same: snappy (300–450 ms) with the
 * emphasized curves for anything that moves or morphs, short fades for what only appears.
 */
object Motion {
    /** Material's emphasized curve: quick start, long gentle settle. For morphs and moves. */
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** Things arriving on screen. */
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** Things leaving the screen. */
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Hover and colour changes. */
    const val SHORT = 150
    /** Fades and small moves. */
    const val MEDIUM = 250
    /** Screen changes. */
    const val LONG = 380
    /** Container transforms (a card becoming a page, a row becoming a dialog). */
    const val MORPH = 420
    /** Leaving: always quicker than arriving. */
    const val EXIT = 200

    /** How far a pressed button or card settles. */
    const val PRESS_SCALE = 0.97f

    fun <T> morphSpec(): FiniteAnimationSpec<T> = tween(MORPH, easing = Emphasized)
    fun <T> pressSpec(): AnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 1400f)

    /** Bounds of a shared element on its way between two screens. */
    val morphBounds = BoundsTransform { _, _ -> tween(MORPH, easing = Emphasized) }

    /**
     * Content inside a morphing container: the old and the new cross-fade in the first half, so
     * the container's surface stays solid while its bounds move (icon and title fly above it).
     */
    val morphEnter: EnterTransition = fadeIn(tween(MORPH / 2, delayMillis = 40, easing = EmphasizedDecelerate))
    val morphExit: ExitTransition = fadeOut(tween(MORPH / 2, easing = LinearOutSlowIn))

    /**
     * Screen to screen: a fade-through with a short slide. Forward = deeper into the app (pack ->
     * search), backward = back out.
     */
    fun <S> AnimatedContentTransitionScope<S>.slide(forward: Boolean): ContentTransform {
        val dir = if (forward) 1 else -1
        return (slideInHorizontally(tween(LONG, easing = Emphasized)) { it / 14 * dir } +
            fadeIn(tween(LONG - 120, delayMillis = 90, easing = EmphasizedDecelerate)))
            .togetherWith(slideOutHorizontally(tween(EXIT, easing = EmphasizedAccelerate)) { -it / 20 * dir } + fadeOut(tween(EXIT - 60)))
    }

    /**
     * Fade-through for a container transform: the outgoing screen fades quickly, the new one
     * scales up from 0.98 while shared elements fly between them.
     */
    fun <S> AnimatedContentTransitionScope<S>.containerFadeThrough(): ContentTransform =
        (fadeIn(tween(LONG - 100, delayMillis = 100, easing = EmphasizedDecelerate)) + scaleIn(tween(MORPH, easing = Emphasized), initialScale = 0.985f))
            .togetherWith(fadeOut(tween(110, easing = androidx.compose.animation.core.LinearEasing)) + scaleOut(tween(MORPH, easing = Emphasized), targetScale = 1.01f))

    /** Subtle crossfade for content swaps in place (tabs, packs). */
    fun <S> AnimatedContentTransitionScope<S>.fadeThrough(direction: Int = 0): ContentTransform =
        (fadeIn(tween(MEDIUM, delayMillis = 60, easing = EmphasizedDecelerate)) + slideInHorizontally(tween(LONG, easing = Emphasized)) { it / 32 * direction })
            .togetherWith(fadeOut(tween(SHORT - 30)))

    /** Overlays that cover the window (settings, guides): fade and settle in from a slight zoom. */
    val overlayEnter: EnterTransition = fadeIn(tween(MEDIUM, easing = EmphasizedDecelerate)) + scaleIn(tween(LONG, easing = Emphasized), initialScale = 0.98f)
    val overlayExit: ExitTransition = fadeOut(tween(EXIT, easing = EmphasizedAccelerate)) + scaleOut(tween(EXIT, easing = EmphasizedAccelerate), targetScale = 0.99f)

    val dialogEnter: EnterTransition = fadeIn(tween(MEDIUM)) + scaleIn(tween(LONG, easing = Emphasized), initialScale = 0.94f)
}

// -- shared elements between screens --

/** The SharedTransitionLayout around the screens; null in previews and tests (no morphs there). */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The AnimatedContent scope of the screen being shown; null outside the screen switcher. */
val LocalNavAnimatedScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Keys of the elements that morph between the home page and a pack. */
object MorphKeys {
    fun packCard(id: Any) = "pack-card:$id"
    fun packIcon(id: Any) = "pack-icon:$id"
    fun packName(id: Any) = "pack-name:$id"
}

/**
 * Which of the home page's cards stands for a pack in the morph: the "Continue" hero or its tile in
 * the grid. The card clicked takes it; coming back from a pack it's the hero (the pack was just opened).
 */
object PackMorph {
    var fromHero by androidx.compose.runtime.mutableStateOf(true)
}

/**
 * A container that morphs between screens (card → page header). Its bounds animate, the content of
 * both sides cross-fades. Does nothing outside a shared transition (previews, tests) or when [enabled] is false.
 */
@Composable
fun Modifier.sharedContainer(key: Any, shape: Shape, enabled: Boolean = true): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val scope = LocalNavAnimatedScope.current ?: return this
    if (!enabled) return this
    return with(shared) {
        this@sharedContainer.sharedBounds(
            rememberSharedContentState(key), scope,
            enter = Motion.morphEnter, exit = Motion.morphExit,
            boundsTransform = Motion.morphBounds,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

/** An element (an icon, a title) that flies from one screen to the same element on the next. */
@Composable
fun Modifier.sharedPiece(key: Any, enabled: Boolean = true, text: Boolean = false): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val scope = LocalNavAnimatedScope.current ?: return this
    if (!enabled) return this
    return with(shared) {
        if (text) this@sharedPiece.sharedBounds(
            rememberSharedContentState(key), scope, boundsTransform = Motion.morphBounds,
            enter = fadeIn(tween(Motion.MORPH, easing = Motion.EmphasizedDecelerate)), exit = fadeOut(tween(Motion.MORPH / 2)),
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(androidx.compose.ui.layout.ContentScale.FillWidth, androidx.compose.ui.Alignment.CenterStart),
            zIndexInOverlay = 2f,
        )
        else this@sharedPiece.sharedElement(rememberSharedContentState(key), scope, boundsTransform = Motion.morphBounds, zIndexInOverlay = 2f)
    }
}

/** While a shared transition runs, measuring passes (subcompositions that are never placed) must not register shared elements. */
val LocalMorphEnabled = compositionLocalOf { true }

// -- dialogs that grow out of what opened them --

/**
 * Where the last click landed: the bounds (in window coordinates) of the innermost [morphSource]
 * under the pointer. A modal opened right after grows out of it.
 */
object MorphOrigin {
    private var rect: Rect? = null
    private var at = 0L

    fun record(r: Rect) { rect = r; at = System.nanoTime() }

    /** The origin if it was recorded within [maxAgeMs]; cleared once taken. */
    fun take(maxAgeMs: Long = 700): Rect? {
        val r = rect?.takeIf { (System.nanoTime() - at) / 1_000_000 < maxAgeMs }
        rect = null
        return r
    }
}

/**
 * Marks a clickable surface as a place dialogs can grow out of. Cheap: it keeps its layout
 * coordinates and reads its bounds only when pressed.
 */
fun Modifier.morphSource(): Modifier = this then MorphSourceElement

private object MorphSourceElement : ModifierNodeElement<MorphSourceNode>() {
    override fun create() = MorphSourceNode()
    override fun update(node: MorphSourceNode) = Unit
    override fun hashCode() = 7
    override fun equals(other: Any?) = other === this
}

private class MorphSourceNode : Modifier.Node(), LayoutAwareModifierNode, PointerInputModifierNode {
    private var coordinates: LayoutCoordinates? = null
    override fun onPlaced(coordinates: LayoutCoordinates) { this.coordinates = coordinates }
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // the initial pass runs from the outside in: the innermost source records last, so it wins
        if (pass == PointerEventPass.Initial &&pointerEvent.type == PointerEventType.Press) {
            coordinates?.takeIf { it.isAttached }?.let { MorphOrigin.record(it.boundsInWindow()) }
        }
    }
    override fun onCancelPointerInput() = Unit
}

/**
 * Hover feedback for clickable surfaces: a hand cursor. (Scaling on hover made text shimmer; cards
 * show hover with their fill instead.)
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.hoverScale(hover: Float = 1f, press: Float = 1f, enabled: Boolean = true): Modifier =
    if (!enabled) this else this.then(Modifier.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)).morphSource()

/** Content column with a readable max width, centered in wide windows. */
fun Modifier.centered(maxWidth: androidx.compose.ui.unit.Dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(androidx.compose.ui.Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()
