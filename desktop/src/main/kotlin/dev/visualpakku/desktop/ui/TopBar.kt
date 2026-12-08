package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import dev.visualpakku.desktop.i18n.trn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import dev.visualpakku.desktop.theme.BlockMetrics
import dev.visualpakku.desktop.theme.PixelLabel
import dev.visualpakku.desktop.theme.pixelCount

/**
 * The header above every screen: where you are (Library › pack, in the pixel face), then the
 * planned changes and the app update (the account sits at the bottom of the rail). A stone strip with a hard bottom edge.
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
    /** In Studio: the first crumb is Studio, not the library. */
    studio: Boolean = false,
    /** The Debug button (only for a pack with a linked instance). */
    debug: @Composable () -> Unit = {},
    /** Starts the pack's linked instance; null when it has none. */
    play: (() -> Unit)? = null,
    /** The game is running right now: the Play button says so instead. */
    playing: Boolean = false,
) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().height(Dimens.headerHeight).background(MaterialTheme.colorScheme.surface)
            .drawBehind {
                // Studio: tinted in its colour from the left, so it's clear which side you're on
                if (studio) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(extra.base.copy(alpha = 0.18f), androidx.compose.ui.graphics.Color.Transparent), endX = size.width * 0.5f))
                // a hard edge under the strip, like a block's dark side
                val w = BlockMetrics.outline.toPx()
                drawRect(extra.hairline, Offset(0f, size.height - w), Size(size.width, w))
            }
            .padding(start = Spacing.xl - 6.dp, end = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (studio) Crumb(S.studio, current = packName == null, icon = Icons.Sparkles, onClick = onHome)
        else Crumb(S.library, current = packName == null, icon = Icons.House, onClick = onHome)
        AnimatedVisibility(packName != null,
            enter = fadeIn(tween(Motion.MEDIUM)) + expandHorizontally(tween(Motion.LONG, easing = Motion.Emphasized)),
            exit = fadeOut(tween(Motion.SHORT)) + shrinkHorizontally(tween(Motion.EXIT, easing = Motion.EmphasizedAccelerate))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Icons.ChevronRight, extra.subtle, 14.dp)
                Crumb(packName.orEmpty(), current = true, onClick = onPack, modifier = Modifier.widthIn(max = 420.dp))
            }
        }
        Spacer(Modifier.weight(1f))
        // only while something is planned
        AnimatedVisibility(packName != null && showChanges && changesCount > 0,
            enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End),
            exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChangesButton(changesCount, onClick = onChanges)
                Spacer(Modifier.width(10.dp))
            }
        }
        debug()
        update()
        accountLabel?.let { AccountChip(it) }
        if (showSettings) IconAction(Icons.Settings, S.settings, extra.muted, onClick = onSettings)
        AnimatedVisibility(packName != null && play != null,
            enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End),
            exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End)) {
            // the main action whenever the pack has a game to start; rightmost (Debug before it keeps its gap)
            BlockButton(onClick = { play?.invoke() }, enabled = !playing, modifier = Modifier.testTag("top-play")) {
                IconLabel(Icons.Play, if (playing) S.running else S.playSpielen)
            }
        }
    }
}

/** One step of the breadcrumb: quiet while it's a way back, bright where you are. */
@Composable
private fun Crumb(label: String, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
                  icon: ImageVector? = null) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val color by animateColorAsState(if (current || hovered) MaterialTheme.colorScheme.onSurface else extra.muted, tween(Motion.SHORT))
    Row(
        modifier.clip(RoundedCornerShape(Radii.md)).hoverable(interaction).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { AppIcon(it, color, 15.dp); Spacer(Modifier.width(8.dp)) }
        Text(label, style = PixelLabel.copy(fontSize = 14.sp), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The signed-in account: a square initial (a little block) and the login. */
@Composable
private fun AccountChip(login: String) {
    val extra = AppTheme.extra
    Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(24.dp).panel(extra.accentSoft, corner = Radii.sm), contentAlignment = Alignment.Center) {
            Text(login.take(1).uppercase(), style = pixelCount(12.sp), color = MaterialTheme.colorScheme.primary)
        }
        Text("@$login", style = MaterialTheme.typography.bodySmall, color = extra.muted)
    }
}

/**
 * The navigation rail on the left: the logo, the library, the most recent packs as their icons
 * (one click switches), and the account and settings at the bottom. A stone column with a hard right
 * edge; places are little blocks, the open one raised with a grass-green marker that slides in from the edge.
 */
@Composable
fun NavRail(
    packs: PackListState,
    selected: PackId?,
    onHome: () -> Unit,
    onOpen: (PackId) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** Studio is open: its entry is active and the packs below are its projects. */
    studio: Boolean = false,
    onStudio: (() -> Unit)? = null,
    studioProjects: Set<String> = emptySet(),
    /** The signed-in GitHub login: shown as a little block above settings (opens settings). */
    account: String? = null,
) {
    val extra = AppTheme.extra
    Column(
        modifier.width(Dimens.railWidth).fillMaxHeight().background(extra.sidebar)
            .drawBehind {
                // the rail's right side: a dark line, like a bevelled block's shaded edge
                val w = BlockMetrics.outline.toPx()
                drawRect(extra.hairline, Offset(size.width - w, 0f), Size(w, size.height))
            }
            .padding(vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // the logo leads home by itself (LocalGoHome)
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { AppLogoIcon(30.dp) }
        Spacer(Modifier.height(Spacing.md))
        RailItem(S.library, active = selected == null && !studio, onClick = onHome) { tint ->
            AppIcon(Icons.House, tint, 20.dp)
        }
        onStudio?.let { open ->
            // the maker's side: its own area
            RailItem(S.studio, active = studio && selected == null, onClick = open) { tint ->
                AppIcon(Icons.Sparkles, if (studio) AppTheme.extra.base else tint, 20.dp)
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Box(Modifier.width(28.dp).height(2.dp).drawBehind {
            // a carved groove: dark line over a light one
            drawRect(extra.bevelDark, size = Size(size.width, size.height / 2))
            drawRect(extra.bevelLight, Offset(0f, size.height / 2), Size(size.width, size.height / 2))
        })
        Spacer(Modifier.height(Spacing.sm))
        val recent = (packs as? PackListState.Success)?.items.orEmpty().filterIsInstance<PackListItem.Loaded>()
            // in Studio: its projects; in the library: everything
            .filter { !studio || it.id.value in studioProjects }
            .sortedByDescending { it.lastOpened ?: 0L }.take(7)
        // the open pack always has its place, even when it isn't among the recent ones
        val shown = recent.map { it.summary }.let { list ->
            val open = (packs as? PackListState.Success)?.items?.filterIsInstance<PackListItem.Loaded>()?.firstOrNull { it.id == selected }?.summary
            if (open != null && list.none { it.id == open.id }) listOf(open) + list.dropLast(1) else list
        }
        // takes all the room between the top and settings, so settings stays at the very bottom
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            shown.forEach { s ->
                RailItem(s.name, active = s.id == selected, onClick = { onOpen(s.id) }) { _ ->
                    PackAvatar(s.id.path, s.name, size = 32.dp, corner = Radii.sm)
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        account?.let { login ->
            RailItem(S.signed(login), active = false, onClick = onSettings) { _ ->
                Box(Modifier.size(26.dp).panel(extra.accentSoft, corner = Radii.sm), contentAlignment = Alignment.Center) {
                    Text(login.take(1).uppercase(), style = pixelCount(12.sp), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        RailItem(S.settings, active = false, onClick = onSettings) { tint -> AppIcon(Icons.Settings, tint, 19.dp) }
    }
}

/**
 * A place in the rail: a 44dp tile with a tooltip. Hovered it lights up; the active one is a raised
 * block with the grass-green marker; pressed, it's pushed in.
 */
@Composable
private fun RailItem(label: String, active: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val marker by animateDpAsState(if (active) 22.dp else if (hovered) 10.dp else 0.dp, spring(dampingRatio = 0.7f, stiffness = 700f))
    val fill by animateColorAsState(if (active) extra.cardActive else if (hovered) extra.cardHover else Color.Transparent, tween(Motion.SHORT))
    val tint = if (active) MaterialTheme.colorScheme.primary else if (hovered) MaterialTheme.colorScheme.onSurface else extra.muted
    val raised = active || hovered
    val shape = RoundedCornerShape(Radii.md)
    WithTooltip(label, label = true) {
        Box(Modifier.width(Dimens.railWidth).height(44.dp), contentAlignment = Alignment.Center) {
            // the marker hugging the rail's left edge: a square-ended bar
            Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(marker).background(MaterialTheme.colorScheme.primary))
            Box(
                Modifier.size(44.dp)
                    .graphicsLayer { translationY = if (pressed) BlockMetrics.pressSink.toPx() else 0f }
                    .border(BlockMetrics.outline, if (raised) extra.outlineHard else Color.Transparent, shape)
                    .clip(shape).background(fill)
                    .drawBehind { if (raised) bevel(extra.bevelLight, extra.bevelDark, pressed, BlockMetrics.bevel.toPx()) }
                    .hoverable(interaction).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) { content(tint) }
        }
    }
}

/**
 * Debug, from anywhere in the pack: shows how the game is doing at a glance (running, crashed,
 * a search for a broken mod going on) and opens the Debug screen.
 */
@Composable
fun DebugChip(s: ModSwitcher, open: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val searching = s.bisect?.let { it.result == null } == true
    val label = when {
        searching -> S.searching
        s.bisect != null -> S.searchDone
        else -> S.modsDisabled(s.offHere)
    }
    // only while a debug session is going on (a search, or mods disabled for testing): it slides in, its dot pulses,
    // and the bug gives a little wiggle now and then; otherwise the debugger lives on the Problems page
    AnimatedVisibility(s.sessionActive, enter = fadeIn(tween(Motion.MEDIUM)) + expandHorizontally(tween(Motion.LONG, easing = Motion.Emphasized), expandFrom = Alignment.End),
        exit = fadeOut(tween(Motion.SHORT)) + shrinkHorizontally(tween(Motion.EXIT, easing = Motion.EmphasizedAccelerate), shrinkTowards = Alignment.End)) {
        // a pulse and a wiggle every few seconds, with real pauses in between (no frames while resting)
        val pulseA = remember { androidx.compose.animation.core.Animatable(1f) }
        val wiggleA = remember { androidx.compose.animation.core.Animatable(0f) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            while (true) {
                pulseA.animateTo(0.35f, tween(450)); pulseA.animateTo(1f, tween(450))
                wiggleA.animateTo(-12f, tween(120)); wiggleA.animateTo(10f, tween(120)); wiggleA.animateTo(-6f, tween(120)); wiggleA.animateTo(0f, tween(120))
                kotlinx.coroutines.delay(2400)
            }
        }
        WithTooltip(S.debugging(s.instance.name)) {
            DebugSessionButton(s, onClick, Modifier.padding(end = 10.dp)) {
                Box(Modifier.graphicsLayer { rotationZ = wiggleA.value }) { AppIcon(Icons.Bug, size = 16.dp) }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(7.dp).graphicsLayer { alpha = pulseA.value }.clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary))
                Spacer(Modifier.width(6.dp))
                Text(label, maxLines = 1, softWrap = false, textDecoration = if (open) androidx.compose.ui.text.style.TextDecoration.Underline else null)
            }
        }
    }
    EndSessionDialog(s)
}
