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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.BlockMetrics
import dev.visualpakku.desktop.theme.Dimens
import dev.visualpakku.desktop.theme.Radii

enum class BlockVariant { Primary, Secondary, Danger, Warning }

/**
 * Bevelled block: light top/left edge, dark bottom/right edge, inverted while pressed,
 * like a button in a block game menu (drawn by us, no game assets).
 */
fun DrawScope.bevel(light: Color, dark: Color, pressed: Boolean, width: Float) {
    val top = if (pressed) dark else light
    val bottom = if (pressed) light else dark
    drawRect(top, Offset.Zero, Size(size.width, width))
    drawRect(top, Offset.Zero, Size(width, size.height))
    drawRect(bottom, Offset(0f, size.height - width), Size(size.width, width))
    drawRect(bottom, Offset(size.width - width, 0f), Size(width, size.height))
}

/**
 * Inset slot, like Minecraft's chat and anvil boxes: dark top/left inner edge, light bottom/right.
 * For text fields, checkbox and switch tracks, segmented tracks.
 */
fun DrawScope.insetBevel(width: Float) {
    val dark = Color(0x8C000000); val light = Color(0x0FFFFFFF)
    drawRect(dark, Offset.Zero, Size(size.width, width))
    drawRect(dark, Offset.Zero, Size(width, size.height))
    drawRect(light, Offset(0f, size.height - width), Size(size.width, width))
    drawRect(light, Offset(size.width - width, 0f), Size(width, size.height))
}

/** An inset slot: the slot fill, a 1dp grey edge (white-ish when focused), an inset bevel, square corners. */
@Composable
fun Modifier.slot(focused: Boolean = false, corner: Dp = Radii.md, border: Color? = null): Modifier {
    val extra = AppTheme.extra
    val edge by animateColorAsState(border ?: if (focused) extra.slotEdgeFocused else extra.slotEdge, tween(Motion.SHORT))
    val shape = RoundedCornerShape(corner)
    return this.then(
        Modifier.border(BlockMetrics.outline, edge, shape).clip(shape).background(extra.slot)
            .drawBehind { insetBevel(BlockMetrics.bevel.toPx()) }
    )
}

/** A raised panel: card fill, hard outer edge, light top/left and dark bottom/right inner edge. */
@Composable
fun Modifier.panel(fill: Color = AppTheme.extra.card, corner: Dp = Radii.lg): Modifier {
    val extra = AppTheme.extra
    val shape = RoundedCornerShape(corner)
    return this.then(
        Modifier.border(BlockMetrics.outline, extra.outlineHard, shape).clip(shape).background(fill)
            .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, BlockMetrics.bevel.toPx()) }
    )
}

/**
 * A clickable block: [fill] with a bevel and a hard edge at rest, a step lighter while hovered, and
 * pushed in while pressed (the bevel inverts and the block sinks a pixel). Clicks go through
 * [interaction] (pass the same source to `clickable`). Also marks the block as an origin for dialogs
 * it opens. [raised] = false draws no bevel (an empty slot that only lights up on hover).
 */
@Composable
fun Modifier.cardSurface(
    interaction: MutableInteractionSource,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radii.lg),
    fill: Color = AppTheme.extra.card,
    hoverFill: Color = AppTheme.extra.cardHover,
    @Suppress("UNUSED_PARAMETER") lift: Boolean = true,
    raised: Boolean = true,
): Modifier {
    val extra = AppTheme.extra
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(if (hovered) hoverFill else fill, tween(Motion.SHORT))
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.pressSpec())
    return this.then(
        Modifier.morphSource()
            .graphicsLayer { translationY = sink * BlockMetrics.pressSink.toPx() }
            .border(BlockMetrics.outline, extra.outlineHard, shape)
            .clip(shape)
            .background(bg)
            .then(if (raised) Modifier.drawBehind { bevel(extra.bevelLight, extra.bevelDark, pressed, BlockMetrics.bevel.toPx()) } else Modifier)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand),
    )
}

/** Height shared by block buttons and text inputs, so they line up side by side. */
val ControlHeight = Dimens.control

/** Fill and ink of a button variant (resting state). */
@Composable
private fun buttonColors(variant: BlockVariant, enabled: Boolean): Pair<Color, Color> {
    val extra = AppTheme.extra
    return when {
        // disabled looks the same for every variant: a flat grey block, not a faded colour
        !enabled -> extra.blockDisabled to extra.subtle
        variant == BlockVariant.Primary -> extra.blockPrimary to extra.onBlockPrimary
        variant == BlockVariant.Secondary -> extra.blockSecondary to MaterialTheme.colorScheme.onSurface
        variant == BlockVariant.Warning -> extra.blockWarning to extra.onBlockWarning
        else -> extra.blockDanger to extra.onBlockDanger
    }
}

/**
 * The app's button: a bevelled block. Primary is grass green, Secondary stone, Danger and Warning
 * their ore colours. Hover lightens it; a press pushes it in (the bevel inverts, the block sinks a pixel).
 */
@Composable
fun BlockButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: BlockVariant = BlockVariant.Primary,
    /** Horizontal inner padding (narrow icon-only buttons use less). */
    horizontalPadding: Dp = 14.dp,
    /** Two halves of a split button square off the sides where they meet. */
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radii.md),
    content: @Composable RowScope.() -> Unit,
) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val (base, fg) = buttonColors(variant, enabled)
    val bg by animateColorAsState(
        when {
            !enabled -> base
            pressed -> lerp(base, Color.Black, 0.12f)
            hovered -> lerp(base, Color.White, 0.10f)
            else -> base
        },
        tween(Motion.SHORT),
    )
    val sink by animateFloatAsState(if (pressed && enabled) 1f else 0f, Motion.pressSpec())
    Row(
        modifier
            .morphSource()
            .graphicsLayer { translationY = sink * BlockMetrics.pressSink.toPx() }
            .defaultMinSize(minHeight = ControlHeight)
            .border(BlockMetrics.outline, extra.outlineHard, shape)
            .clip(shape)
            .background(bg)
            .drawBehind { if (enabled) bevel(extra.bevelLight, extra.bevelDark, pressed, BlockMetrics.bevel.toPx()) }
            .hoverable(interaction, enabled)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(interactionSource = interaction, indication = FocusRing, enabled = enabled, role = Role.Button, onClick = onClick)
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
