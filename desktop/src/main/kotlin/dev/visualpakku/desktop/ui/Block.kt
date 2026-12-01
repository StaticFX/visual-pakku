package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Dimens
import dev.visualpakku.desktop.theme.Radii

enum class BlockVariant { Primary, Secondary, Danger, Warning }

/**
 * Edge highlight of a raised surface. Draws nothing unless the theme gives the edges a colour (the
 * current look has none: surfaces are told apart by their fill).
 */
fun DrawScope.bevel(light: Color, dark: Color, pressed: Boolean, width: Float) {
    if (light.alpha == 0f && dark.alpha == 0f) return
    val top = if (pressed) dark else light
    val bottom = if (pressed) light else dark
    drawRect(top, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(top, Offset.Zero, androidx.compose.ui.geometry.Size(width, size.height))
    drawRect(bottom, Offset(0f, size.height - width), androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(bottom, Offset(size.width - width, 0f), androidx.compose.ui.geometry.Size(width, size.height))
}

/** Kept for older drawing code; flat inputs need no inner shadow. */
@Suppress("UNUSED_PARAMETER")
fun DrawScope.insetBevel(width: Float) = Unit

/**
 * An input well: the slot fill with a hairline edge that turns accent while focused. For text
 * fields, checkbox and switch tracks, segmented tracks.
 */
@Composable
fun Modifier.slot(focused: Boolean = false, corner: Dp = Radii.md, border: Color? = null): Modifier {
    val extra = AppTheme.extra
    val edge by animateColorAsState(
        border ?: if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f) else extra.outlineHard.copy(alpha = 0.7f), tween(Motion.SHORT),
    )
    val shape = RoundedCornerShape(corner)
    return this.then(Modifier.clip(shape).background(extra.slot).border(1.dp, edge, shape))
}

/** A card on the page: its own fill and rounded corners, no border. */
@Composable
fun Modifier.panel(fill: Color = AppTheme.extra.card, corner: Dp = Radii.lg): Modifier {
    val shape = RoundedCornerShape(corner)
    return this.then(Modifier.clip(shape).background(fill))
}

/**
 * A clickable card: [fill] at rest, a step lighter and lifted on a soft shadow while hovered,
 * settling a little while pressed. Clicks go through [interaction] (pass the same source to
 * `clickable`). Also marks the card as an origin for dialogs it opens.
 */
@Composable
fun Modifier.cardSurface(
    interaction: MutableInteractionSource,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radii.lg),
    fill: Color = AppTheme.extra.card,
    hoverFill: Color = AppTheme.extra.cardHover,
    lift: Boolean = true,
): Modifier {
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(if (hovered) hoverFill else fill, tween(Motion.SHORT))
    val elevation by androidx.compose.animation.core.animateDpAsState(if (hovered && lift) 14.dp else 0.dp, tween(Motion.MEDIUM, easing = Motion.Emphasized))
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, Motion.pressSpec())
    return this.then(
        Modifier.morphSource()
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                shadowElevation = elevation.toPx(); this.shape = shape; clip = true
            }
            .background(bg)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand),
    )
}

/** Height shared by buttons and text inputs, so they line up side by side. */
val ControlHeight = Dimens.control

/** Fill and ink of a button variant (resting state). */
@Composable
private fun buttonColors(variant: BlockVariant, enabled: Boolean): Pair<Color, Color> {
    val extra = AppTheme.extra
    val scheme = MaterialTheme.colorScheme
    return when {
        // disabled looks the same for every variant: a quiet fill, not a faded colour
        !enabled -> extra.cardHover.copy(alpha = 0.6f) to extra.subtle
        variant == BlockVariant.Primary -> scheme.primary to scheme.onPrimary
        variant == BlockVariant.Secondary -> extra.cardActive to scheme.onSurface
        variant == BlockVariant.Warning -> extra.warning to Color(0xFF2A1A00)
        else -> Color(0xFFD9464B) to Color.White
    }
}

/**
 * The app's button. Primary is the accent, Secondary a raised neutral, Danger and Warning their
 * status colours. Hover lightens it, a press settles it a little (scale and darken).
 */
@Composable
fun BlockButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: BlockVariant = BlockVariant.Primary,
    /** Horizontal inner padding (narrow icon-only buttons use less). */
    horizontalPadding: Dp = 14.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val (base, fg) = buttonColors(variant, enabled)
    val bg by animateColorAsState(
        when {
            !enabled -> base
            pressed -> lerp(base, Color.Black, 0.10f)
            hovered -> lerp(base, Color.White, if (variant == BlockVariant.Secondary) 0.06f else 0.12f)
            else -> base
        },
        tween(Motion.SHORT),
    )
    val scale by animateFloatAsState(if (pressed && enabled) Motion.PRESS_SCALE else 1f, Motion.pressSpec())
    val shape = RoundedCornerShape(Radii.md)
    Row(
        modifier
            .morphSource()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .defaultMinSize(minHeight = ControlHeight)
            .clip(shape)
            .background(bg)
            .hoverable(interaction, enabled)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            val style = if (variant == BlockVariant.Secondary) MaterialTheme.typography.labelLarge else dev.visualpakku.desktop.theme.PixelLabel
            ProvideTextStyle(style.copy(color = fg)) { content() }
        }
    }
}
