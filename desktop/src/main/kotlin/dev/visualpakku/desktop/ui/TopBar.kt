package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Dimens
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing

/**
 * The header above every screen: where you are (Library › pack), then the planned changes, the app
 * update, the account and settings. Flat on the page; the navigation rail does the framing.
 */
@Composable
fun TopBar(
    packName: String?,
    changesCount: Int,
    onHome: () -> Unit,
    onPack: () -> Unit,
    onChanges: () -> Unit,
    onSettings: () -> Unit,
    accountLabel: String?,
    /** The planned-changes button; hidden where the pack status already shows it. */
    showChanges: Boolean = true,
    /** The app update control (shown only when there is one). */
    update: @Composable () -> Unit = {},
    /** Settings in the header; off when the navigation rail has them. */
    showSettings: Boolean = true,
) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().height(Dimens.headerHeight).padding(start = Spacing.xl - 6.dp, end = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb(tr("Library", "Bibliothek"), current = packName == null, icon = Icons.House, onClick = onHome)
        androidx.compose.animation.AnimatedVisibility(packName != null,
            enter = androidx.compose.animation.fadeIn(tween(Motion.MEDIUM)) + androidx.compose.animation.expandHorizontally(tween(Motion.LONG, easing = Motion.Emphasized)),
            exit = androidx.compose.animation.fadeOut(tween(Motion.SHORT)) + androidx.compose.animation.shrinkHorizontally(tween(Motion.EXIT, easing = Motion.EmphasizedAccelerate))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Icons.ChevronRight, extra.subtle, 14.dp)
                Crumb(packName.orEmpty(), current = true, onClick = onPack, modifier = Modifier.widthIn(max = 420.dp))
            }
        }
        Spacer(Modifier.weight(1f))
        // only while something is planned
        androidx.compose.animation.AnimatedVisibility(packName != null && showChanges && changesCount > 0,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(expandFrom = Alignment.End),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally(shrinkTowards = Alignment.End)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChangesButton(changesCount, onChanges)
                Spacer(Modifier.width(10.dp))
            }
        }
        update()
        accountLabel?.let { AccountChip(it) }
        if (showSettings) IconAction(Icons.Settings, tr("Settings", "Einstellungen"), extra.muted, onClick = onSettings)
    }
}

/** One step of the breadcrumb: quiet while it's a way back, bright where you are. */
@Composable
private fun Crumb(label: String, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
                  icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val color by animateColorAsState(if (current || hovered) MaterialTheme.colorScheme.onSurface else extra.muted, tween(Motion.SHORT))
    Row(
        modifier.clip(RoundedCornerShape(Radii.md)).hoverable(interaction).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { AppIcon(it, color, 15.dp); Spacer(Modifier.width(8.dp)) }
        Text(label, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The signed-in account: a round initial and the login. */
@Composable
private fun AccountChip(login: String) {
    val extra = AppTheme.extra
    Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(extra.accentSoft), contentAlignment = Alignment.Center) {
            Text(login.take(1).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text("@$login", style = MaterialTheme.typography.bodySmall, color = extra.muted)
    }
}

/**
 * The navigation rail on the left: the logo, the library, the most recent packs as their icons
 * (one click switches), create/import, and settings at the bottom. The open place carries an accent
 * marker that slides in from the edge.
 */
@Composable
fun NavRail(
    packs: PackListState,
    selected: PackId?,
    onHome: () -> Unit,
    onOpen: (PackId) -> Unit,
    onCreate: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = AppTheme.extra
    Column(
        modifier.width(Dimens.railWidth).fillMaxHeight().background(extra.sidebar).padding(vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radii.md)).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onHome),
            contentAlignment = Alignment.Center) { AppLogoIcon(30.dp) }
        Spacer(Modifier.height(Spacing.md))
        RailItem(tr("Library", "Bibliothek"), active = selected == null, onClick = onHome) { tint ->
            AppIcon(Icons.House, tint, 20.dp)
        }
        Spacer(Modifier.height(Spacing.sm))
        Box(Modifier.width(28.dp).height(1.dp).background(extra.hairline))
        Spacer(Modifier.height(Spacing.sm))
        val recent = (packs as? PackListState.Success)?.items.orEmpty().filterIsInstance<PackListItem.Loaded>()
            .sortedByDescending { it.lastOpened ?: 0L }.take(7)
        // the open pack always has its place, even when it isn't among the recent ones
        val shown = recent.map { it.summary }.let { list ->
            val open = (packs as? PackListState.Success)?.items?.filterIsInstance<PackListItem.Loaded>()?.firstOrNull { it.id == selected }?.summary
            if (open != null && list.none { it.id == open.id }) listOf(open) + list.dropLast(1) else list
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            shown.forEach { s ->
                RailItem(s.name, active = s.id == selected, onClick = { onOpen(s.id) }) { _ ->
                    PackAvatar(s.id.path, s.name, size = 36.dp, corner = Radii.md)
                }
            }
            RailItem(tr("Create / Import", "Erstellen / Importieren"), active = false, onClick = onCreate, dashed = true) { tint ->
                AppIcon(Icons.Plus, tint, 18.dp)
            }
        }
        Spacer(Modifier.weight(1f))
        RailItem(tr("Settings", "Einstellungen"), active = false, onClick = onSettings) { tint -> AppIcon(Icons.Settings, tint, 19.dp) }
    }
}

/** A place in the rail: a 44dp tile with a tooltip; the active one is filled and marked. */
@Composable
private fun RailItem(label: String, active: Boolean, onClick: () -> Unit, dashed: Boolean = false, content: @Composable (Color) -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val marker by animateDpAsState(if (active) 22.dp else if (hovered) 10.dp else 0.dp, spring(dampingRatio = 0.7f, stiffness = 700f))
    val fill by animateColorAsState(if (active) extra.accentSoft else if (hovered) extra.cardHover else Color.Transparent, tween(Motion.SHORT))
    val tint = if (active) MaterialTheme.colorScheme.primary else if (hovered) MaterialTheme.colorScheme.onSurface else extra.muted
    WithTooltip(label) {
        Box(Modifier.width(Dimens.railWidth).height(44.dp), contentAlignment = Alignment.Center) {
            // the marker hugging the rail's left edge
            Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(marker)
                .clip(RoundedCornerShape(topEnd = Radii.xs, bottomEnd = Radii.xs)).background(MaterialTheme.colorScheme.primary))
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(Radii.lg)).background(fill)
                    .then(if (dashed) Modifier.dashedOutline(extra.outlineHard) else Modifier)
                    .hoverable(interaction).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) { content(tint) }
        }
    }
}

/** A thin dashed outline (the "add" tile). */
private fun Modifier.dashedOutline(color: Color): Modifier = this.then(Modifier.drawBehind {
    val stroke = 1.2.dp.toPx()
    drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(Radii.lg.toPx()),
        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke,
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
})
