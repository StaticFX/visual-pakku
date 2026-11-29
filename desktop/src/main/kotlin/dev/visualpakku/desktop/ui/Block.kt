package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme

enum class BlockVariant { Primary, Secondary, Danger, Warning }

/**
 * Bevelled block: light top/left edge, dark bottom/right edge, inverted while pressed,
 * like a button in a block game menu (drawn by us, no game assets).
 */
fun DrawScope.bevel(light: Color, dark: Color, pressed: Boolean, width: Float) {
    val top = if (pressed) dark else light
    val bottom = if (pressed) light else dark
    drawRect(top, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(top, Offset.Zero, androidx.compose.ui.geometry.Size(width, size.height))
    drawRect(bottom, Offset(0f, size.height - width), androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(bottom, Offset(size.width - width, 0f), androidx.compose.ui.geometry.Size(width, size.height))
}

/**
 * Inset slot, like Minecraft's chat and anvil boxes: dark top/left inner edge, light bottom/right.
 * For text fields, checkbox and switch tracks, segmented tracks.
 */
fun DrawScope.insetBevel(width: Float) {
    val dark = Color(0x8C000000); val light = Color(0x0FFFFFFF)
    drawRect(dark, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(dark, Offset.Zero, androidx.compose.ui.geometry.Size(width, size.height))
    drawRect(light, Offset(0f, size.height - width), androidx.compose.ui.geometry.Size(size.width, width))
    drawRect(light, Offset(size.width - width, 0f), androidx.compose.ui.geometry.Size(width, size.height))
}

/** An inset slot: [slot] fill, 1dp grey edge (white-ish when focused), inset bevel, 2dp corners. */
fun Modifier.slot(focused: Boolean = false, corner: androidx.compose.ui.unit.Dp = 2.dp, border: Color? = null): Modifier = this.then(
    Modifier.border(1.dp, border ?: if (focused) Color(0xFFBFBFBF) else Color(0xFF4A4A4A), RoundedCornerShape(corner))
        .clip(RoundedCornerShape(corner)).background(Color(0xFF0F0F0F))
        .drawBehind { insetBevel(2.dp.toPx()) }
)

/** A raised panel: card fill, hard outer edge, light top/left and dark bottom/right inner edge. */
@Composable
fun Modifier.panel(fill: Color = AppTheme.extra.card, corner: androidx.compose.ui.unit.Dp = 3.dp): Modifier {
    val extra = AppTheme.extra
    return this.then(
        Modifier.border(1.dp, extra.outlineHard, RoundedCornerShape(corner)).clip(RoundedCornerShape(corner)).background(fill)
            .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, 2.dp.toPx()) }
    )
}

/** Height shared by block buttons and text inputs, so they line up side by side. */
val ControlHeight = 36.dp

@Composable
fun BlockButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: BlockVariant = BlockVariant.Primary,
    /** Horizontal inner padding (narrow icon-only buttons use less). */
    horizontalPadding: androidx.compose.ui.unit.Dp = 14.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val (base, fg) = when {
        // disabled looks the same for every variant: a flat grey block, not a faded colour
        !enabled -> Color(0xFF262626) to extra.subtle
        variant == BlockVariant.Primary -> Color(0xFF4F8A32) to Color(0xFFF3FCEB)
        variant == BlockVariant.Secondary -> extra.cardHover to MaterialTheme.colorScheme.onSurface
        variant == BlockVariant.Warning -> Color(0xFFC48A1C) to Color(0xFF1E1400)
        else -> Color(0xFF9E322C) to Color(0xFFFFEEEC)
    }
    val bg by animateColorAsState(
        when {
            !enabled -> base
            pressed -> lerp(base, Color.Black, 0.12f)
            hovered -> lerp(base, Color.White, 0.10f)
            else -> base
        },
        tween(Motion.SHORT),
    )
    val shape = RoundedCornerShape(2.dp)
    Row(
        modifier
            .defaultMinSize(minHeight = ControlHeight)
            .border(1.dp, Color.Black.copy(alpha = 0.6f), shape)
            .clip(shape)
            .background(bg)
            .drawBehind { if (enabled) bevel(extra.bevelLight, extra.bevelDark, pressed, 2.dp.toPx()) }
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
