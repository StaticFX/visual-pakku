package dev.visualpakku.desktop.ui

// The UI kit: the shared building blocks every screen is made of. Screens compose these instead of
// building their own card, heading, tag, row or dialog footer, so the app looks and behaves the same
// everywhere. Lives in the `ui` package (no extra imports); the files are under ui/kit/.
//
//   Tone            what a thing is about (neutral, good, warning, error, pending, base) -> its colour
//   SectionLabel    the one heading above a group of things ("Updates available 3")
//   SurfaceCard     the one card: optional header (icon, title, subtitle, tone strip, trailing), content;
//                   onClick/selected for cards you pick or open
//   Modifier.card() the card look for lists, editors and canvases that can't be a SurfaceCard
//   ProblemCard     a SurfaceCard for problems (ProblemCard.kt)
//   Tag / Pill      a small label for a state ("beta", "Disabled", "3")
//   ListRow         one line in a list: leading, title + subline, trailing; hover and click
//   SplitButton     a block button with an attached second half (× to end, ▾ for more)
//   DialogActions   the footer of every dialog: a quiet link on the left, buttons on the right
//   BlockButton, TextLink, IconAction, Modal, DialogTitle, CenteredMessage, CheckingState: as before

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.BlockMetrics
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing

/** What something is about; decides its colour everywhere (tags, card headers, icons). */
enum class Tone { NEUTRAL, GOOD, WARNING, ERROR, PENDING, BASE }

@Composable
fun toneColor(t: Tone): Color = when (t) {
    Tone.NEUTRAL -> AppTheme.extra.muted
    Tone.GOOD -> MaterialTheme.colorScheme.primary
    Tone.WARNING -> AppTheme.extra.warning
    Tone.ERROR -> MaterialTheme.colorScheme.error
    Tone.PENDING -> AppTheme.extra.pending
    Tone.BASE -> AppTheme.extra.base
}

/**
 * The heading above a group of things: small, semibold, quiet. [leading] goes in front (a checkbox, a
 * mark), [count] follows the text in a quieter colour, [hint] after it in a quieter one still, and
 * [trailing] sits at the far right (a link, a toggle).
 */
@Composable
fun SectionLabel(
    text: String, modifier: Modifier = Modifier, count: Int? = null, color: Color = AppTheme.extra.muted,
    hint: String? = null,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        leading?.invoke(this)
        // the label part takes the free width (so [trailing] sits at the far right) but only shrinks its text
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(text, Modifier.weight(1f, fill = false), style = PixelSection, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            count?.let { Text("$it", style = PixelSection, color = AppTheme.extra.subtle) }
            hint?.let { Text(it, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.invoke(this)
    }
}

/**
 * The one card. Without a [title] it's a plain stone block around [content]. With one it gets a
 * header: [icon], title, [subtitle] under it, and [trailing] at the right (a tag, a button, an ×).
 * A [tone] other than neutral tints only the header strip and colours the icon.
 */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: Tone = Tone.NEUTRAL,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(Spacing.lg),
    /** Space between the content's items (0 for rows that bring their own). */
    spacing: androidx.compose.ui.unit.Dp = Spacing.md,
    /** A card you pick or open: a raised block that lights up on hover and sinks when pressed. */
    onClick: (() -> Unit)? = null,
    /** Picked (one of several choices): a green edge. */
    selected: Boolean = false,
    enabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val extra = AppTheme.extra
    val ink = toneColor(tone)
    val shape = MaterialTheme.shapes.large
    // a disabled card is a plain one: no hover light, no hand cursor
    val surface = if (onClick == null || !enabled) Modifier.clip(shape).background(if (selected) extra.cardActive else extra.card)
    else {
        val interaction = remember { MutableInteractionSource() }
        Modifier.cardSurface(interaction, shape, fill = if (selected) extra.cardActive else extra.card)
            .clickable(interactionSource = interaction, indication = FocusRing, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    val edge by androidx.compose.animation.animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
    Column(modifier.fillMaxWidth().then(surface).border(BlockMetrics.outline, edge, shape)) {
        if (title != null) CardHeader(title, subtitle, icon, ink, if (tone == Tone.NEUTRAL) extra.card else lerp(extra.card, ink, 0.14f), trailing)
        content?.let { Column(Modifier.fillMaxWidth().padding(contentPadding), verticalArrangement = Arrangement.spacedBy(spacing)) { it() } }
    }
}

/** A card's header strip: icon, title (and a subtitle), trailing. Shared by [SurfaceCard] and [ProblemCard]. */
@Composable
internal fun CardHeader(
    title: String, subtitle: String?, icon: ImageVector?, ink: Color, fill: Color,
    trailing: (@Composable RowScope.() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().background(fill).padding(start = Spacing.lg, end = 10.dp, top = Spacing.sm, bottom = Spacing.sm).heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        icon?.let { AppIcon(it, ink, 18.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.invoke(this)
    }
}

/**
 * A small label for a state ("beta", "Disabled", "3"): square, tinted by its [tone] (or an exact
 * [color], e.g. a platform's). [filled] for counts that need to stand out.
 */
@Composable
fun Tag(
    text: String, tone: Tone = Tone.NEUTRAL, modifier: Modifier = Modifier, filled: Boolean = false, icon: ImageVector? = null, color: Color? = null,
    /** In front of the text instead of [icon]: a pixel mark, a logo. */
    leading: (@Composable () -> Unit)? = null,
) {
    val c = color ?: toneColor(tone)
    val shape = RoundedCornerShape(Radii.sm)
    Row(modifier.clip(shape).background(c.copy(alpha = if (filled) 0.20f else 0.12f)).border(BlockMetrics.outline, c.copy(alpha = 0.35f), shape)
        .padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        leading?.invoke() ?: icon?.let { AppIcon(it, c, 12.dp) }
        Text(text, color = c, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/**
 * One line in a list: [leading] (icon, checkbox, avatar), [title] with an optional [subtitle] under
 * it, [trailing] at the right. Hover lights it up when it's clickable; [selected] keeps it lit.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = when { selected -> extra.cardActive; hovered && onClick != null -> extra.cardHover; else -> Color.Transparent }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.md)).background(fill).hoverable(interaction)
            .then(if (onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interaction, indication = FocusRing, role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 36.dp).padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.invoke(this)
    }
}

/**
 * A block button with an attached second half ([secondary]: an ×, a ▾), joined so it reads as one
 * control. Each half presses on its own. [showSecondary] slides the second half in and out.
 */
@Composable
fun SplitButton(
    onClick: () -> Unit,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    variant: BlockVariant = BlockVariant.Secondary,
    enabled: Boolean = true,
    secondaryEnabled: Boolean = enabled,
    secondaryTooltip: String? = null,
    showSecondary: Boolean = true,
    secondary: @Composable RowScope.() -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        BlockButton(onClick = onClick, enabled = enabled, variant = variant, modifier = Modifier.fillMaxHeight(),
            shape = if (showSecondary) RoundedCornerShape(topStart = Radii.md, bottomStart = Radii.md) else RoundedCornerShape(Radii.md), content = content)
        androidx.compose.animation.AnimatedVisibility(showSecondary,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(expandFrom = Alignment.Start),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally(shrinkTowards = Alignment.Start)) {
            val half = @Composable {
                BlockButton(onClick = onSecondary, enabled = secondaryEnabled, variant = variant, horizontalPadding = 10.dp,
                    modifier = Modifier.fillMaxHeight().offset(x = -BlockMetrics.outline),
                    shape = RoundedCornerShape(topEnd = Radii.md, bottomEnd = Radii.md), content = secondary)
            }
            if (secondaryTooltip != null) WithTooltip(secondaryTooltip) { half() } else half()
        }
    }
}

/**
 * The footer of every dialog: [leading] (a quiet link like "Tick all") on the left, the buttons on the
 * right with the main one last.
 */
@Composable
fun DialogActions(modifier: Modifier = Modifier, leading: (@Composable RowScope.() -> Unit)? = null, buttons: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        leading?.invoke(this)
        Spacer(Modifier.weight(1f))
        buttons()
    }
}

/**
 * The card's look as a modifier, for what can't be a [SurfaceCard]: a scrolling list (LazyColumn), an
 * editor or a canvas drawn as a card. Same shape and fill as every card.
 */
@Composable
fun Modifier.card(selected: Boolean = false): Modifier =
    this.clip(MaterialTheme.shapes.large).background(if (selected) AppTheme.extra.cardActive else AppTheme.extra.card)
