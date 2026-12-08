package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing

/*
 * A pack is for four things, and its header shows them as four slots under its name, like a hotbar:
 * Mods (one pack from every source), Problems (what keeps the game from starting, with fixes),
 * Play (the pack in any launcher) and Share (with friends). Each slot says how that part stands, so
 * the row doubles as the pack's status; the open one wears the white selector frame. Planned changes
 * aren't a slot: they're the safety step under all four (the button in the top bar).
 */

/** The four parts of a pack, in the order of the slots. */
enum class Pillar {
    MODS, PROBLEMS, PLAY, SHARE;

    val label: String get() = when (this) {
        MODS -> S.content
        PROBLEMS -> S.problems
        PLAY -> S.playSpielen
        SHARE -> S.share
    }

    val icon get() = when (this) {
        MODS -> Icons.Package
        PROBLEMS -> Icons.TriangleAlert
        PLAY -> Icons.Play
        SHARE -> Icons.Share2
    }
}

/** How loud a slot's status is: quiet (nothing to do), go (something ready to move on), warn, error. */
enum class SlotTone { QUIET, GO, WARN, ERROR }

/**
 * What a slot says under its name: a quiet [lead] ("BMC2 in Prism · ") and the part that wants
 * attention ([news], coloured by [tone]). [weight] is how much there is to do; when it goes up the
 * slot's icon gives a little hop.
 */
data class SlotStatus(val lead: String, val news: String? = null, val tone: SlotTone = SlotTone.QUIET, val weight: Int = 0,
    /** The quick info at the right of the slot's name: a word or two ("12 updates", "Ready"). */
    val short: String = "")

@Composable
private fun toneInk(t: SlotTone): Color = when (t) {
    SlotTone.QUIET -> AppTheme.extra.muted
    SlotTone.GO -> MaterialTheme.colorScheme.primary
    SlotTone.WARN -> AppTheme.extra.warning
    SlotTone.ERROR -> MaterialTheme.colorScheme.error
}

/** Each slot's status line, from the pack's state. [checking]: the problems aren't worked out yet. */
fun slotStatuses(details: PackDetails, s: PackFlowState, checking: Boolean): Map<Pillar, SlotStatus> {
    val mods = details.projects.count { it.kind == ProjectKind.MOD }
    val modsLead = S.modsMods(mods)
    val updates = s.updates ?: 0
    // a loader that doesn't fit the mods stops the game as surely as a missing dependency
    val stopping = s.errors + (if (s.loaderUnmet.isNotEmpty()) 1 else 0)
    val lookAt = s.warnings + (if (s.sourceMoves.isNotEmpty()) 1 else 0)
    val inst = s.instanceName?.let { name -> s.launcher?.let { S.sS2(name, it.displayName.substringBefore(' ')) } ?: name }
    return mapOf(
        Pillar.MODS to if (updates > 0) SlotStatus("$modsLead · ", S.updatesUpdates(updates), SlotTone.GO, updates,
                S.updatesUpdates(updates))
            else SlotStatus(modsLead, short = modsLead),
        Pillar.PROBLEMS to when {
            s.crashed -> SlotStatus("", S.gameCrashed, SlotTone.ERROR, stopping + 1, S.crashed)
            checking -> SlotStatus(S.checkingDotsWird, short = S.checkingDots)
            stopping > 0 -> SlotStatus("", S.stopGame(stopping), SlotTone.ERROR, stopping, S.stopping(stopping))
            lookAt > 0 -> SlotStatus("", S.things(lookAt), SlotTone.WARN, lookAt,
                S.lookAt(lookAt))
            else -> SlotStatus(S.noProblems, short = S.none)
        },
        Pillar.PLAY to when {
            inst == null -> SlotStatus(S.notLauncher, short = S.notSet)
            s.notInGame == null -> SlotStatus(S.instDots(inst), short = S.checkingDots)
            s.duplicatesInGame > 0 -> SlotStatus("$inst · ", S.modsInstalledTwice(s.duplicatesInGame), SlotTone.ERROR, s.duplicatesInGame, S.installedTwice)
            s.notInGame > 0 -> SlotStatus("$inst · ", S.changesWaiting(s.notInGame), SlotTone.GO, s.notInGame, S.sUpdate(s.notInGame))
            s.onlyInGame > 0 -> SlotStatus("$inst · ", S.changesMade(s.onlyInGame), SlotTone.WARN, s.onlyInGame, S.madeThere(s.onlyInGame))
            else -> SlotStatus(S.inst(inst), short = S.ready)
        },
        Pillar.SHARE to when {
            !s.tracked -> SlotStatus(S.noSaved, short = S.notSaved)
            s.notSaved > 0 -> SlotStatus(if (s.hasRemote) "GitHub · " else "", S.unsavedChangesUngesicherte(s.notSaved), SlotTone.GO, s.notSaved, S.sUnsaved(s.notSaved))
            s.hasRemote && s.incoming > 0 -> SlotStatus("GitHub · ", S.newVersionsOnline(s.incoming), SlotTone.GO, s.incoming, S.sNew(s.incoming))
            s.hasRemote && s.notShared > 0 -> SlotStatus("GitHub · ", S.versionsUpload(s.notShared), SlotTone.GO, s.notShared, S.sUpload(s.notShared))
            s.hasRemote -> SlotStatus(S.gitHubUp, short = S.upDate)
            else -> SlotStatus(S.onlyComputer, short = S.onlyHere)
        },
    )
}

/**
 * The top of a pack: its icon and name (the home page's card morphs into these), what it's for
 * (Minecraft, loader, version, the modpack it's based on), its settings menu, then the four slots.
 */
@Composable
fun PackHeader(
    details: PackDetails, pack: PackCardActions, statuses: Map<Pillar, SlotStatus>,
    selected: Pillar, onSelect: (Pillar) -> Unit, onLoader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sum = details.summary
    val extra = AppTheme.extra
    val morph = LocalMorphEnabled.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Row(Modifier.fillMaxWidth().sharedContainer(MorphKeys.packCard(sum.id.value), RoundedCornerShape(Radii.lg), enabled = morph),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            WithTooltip(S.changeIcon) {
                Box(Modifier.hoverScale().clip(RoundedCornerShape(Radii.sm)).clickable(onClick = pack.onChangeIcon)) {
                    MorphPackAvatar(sum.id, sum.name, 44.dp, Radii.sm, morph)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sum.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sharedPiece(MorphKeys.packName(sum.id.value), enabled = morph, text = true))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    @Composable fun dot() = Text("·", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    sum.mcVersions.firstOrNull()?.let { Text("Minecraft $it", style = MaterialTheme.typography.bodySmall, color = extra.muted); dot() }
                    sum.loaders.firstOrNull()?.let { l ->
                        // the loader version is changed from here (it used to be a tab of its own)
                        TextLink("${l.displayName} ${l.version}".trim(), onLoader, color = AppTheme.extra.muted, inline = true, tooltip = S.changeLoader)
                    }
                    sum.version.takeIf { it.isNotBlank() }?.let { v ->
                        dot(); Text(S.versionAppVersion(v.removePrefix("v")), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    LocalBase.current?.let { b ->
                        dot()
                        TextLink(S.basedBName(b.name, b.version), b.onOpenPage, color = AppTheme.extra.muted, inline = true, tooltip = S.openPageSeite)
                        if (!b.newer.isNullOrEmpty() && b.planned == null) {
                            TextLink(S.newVersion, b.onReview, inline = true, tooltip = S.see)
                        }
                    }
                }
            }
            PackMenu(pack)
        }
        PillarBar(selected, statuses, onSelect)
    }
}

private val SlotHeight = 44.dp
private val SlotGap = Spacing.sm

/**
 * The four slots. The selector frame glides to the slot picked, with a touch of overshoot, the way a
 * hotbar's selection jumps.
 */
@Composable
fun PillarBar(selected: Pillar, statuses: Map<Pillar, SlotStatus>, onSelect: (Pillar) -> Unit) {
    val frame = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = (maxWidth - SlotGap * 3) / 4
        val x by animateDpAsState((w + SlotGap) * selected.ordinal, spring(dampingRatio = 0.85f, stiffness = 420f), label = "selector")
        Row(horizontalArrangement = Arrangement.spacedBy(SlotGap)) {
            Pillar.entries.forEach { p ->
                PillarSlot(p, statuses[p] ?: SlotStatus(""), p == selected, Modifier.width(w)) { onSelect(p) }
            }
        }
        // the selector: a white frame just outside the slot, drawn over it
        Box(Modifier.offset(x = x - 3.dp, y = (-3).dp).size(w + 6.dp, SlotHeight + 6.dp)
            .border(2.dp, frame, RoundedCornerShape(Radii.md + 2.dp)))
    }
}

@Composable
private fun PillarSlot(pillar: Pillar, status: SlotStatus, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ink by animateColorAsState(if (selected || hovered) MaterialTheme.colorScheme.onSurface else extra.muted, tween(Motion.SHORT))
    val iconInk by animateColorAsState(when {
        status.tone == SlotTone.ERROR || status.tone == SlotTone.WARN -> toneInk(status.tone)
        selected -> MaterialTheme.colorScheme.primary
        else -> ink
    }, tween(Motion.SHORT))
    // more to do than a moment ago: the icon hops once
    val hop = remember { Animatable(0f) }
    var lastWeight by remember { mutableStateOf(status.weight) }
    LaunchedEffect(status.weight) {
        if (status.weight > lastWeight) {
            hop.animateTo(1f, tween(110, easing = Motion.EmphasizedDecelerate))
            hop.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 700f))
        }
        lastWeight = status.weight
    }
    Column(
        modifier.height(SlotHeight)
            .cardSurface(interaction, RoundedCornerShape(Radii.md), fill = if (selected) extra.cardActive else extra.card,
                hoverFill = if (selected) extra.cardActive else extra.cardHover)
            .clickable(interactionSource = interaction, indication = FocusRing, role = Role.Tab, onClick = onClick)
            // no status line under the name (it didn't help); the icon's colour and hop carry it, screen readers get it in words
            .semantics { this.selected = selected; stateDescription = listOfNotNull(status.lead.ifEmpty { null }, status.news).joinToString(" ") }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.graphicsLayer {
                translationY = -hop.value * 4.dp.toPx()
                scaleX = 1f + hop.value * 0.12f; scaleY = 1f + hop.value * 0.12f
            }) { AppIcon(pillar.icon, iconInk, 16.dp) }
            Text(pillar.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), color = ink, maxLines = 1)
            Spacer(Modifier.weight(1f))
            // quick info on the right, in the same line; a new one rolls in from below
            AnimatedContent(
                targetState = status,
                transitionSpec = {
                    (slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 2 } + fadeIn(tween(Motion.MEDIUM)))
                        .togetherWith(slideOutVertically(tween(Motion.EXIT, easing = Motion.EmphasizedAccelerate)) { -it / 2 } + fadeOut(tween(Motion.EXIT)))
                },
                contentKey = { it.short + it.tone },
                label = "slot-short",
            ) { st ->
                Text(st.short, style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (st.tone == SlotTone.QUIET) FontWeight.Normal else FontWeight.SemiBold),
                    color = if (st.tone == SlotTone.QUIET) extra.subtle else toneInk(st.tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// -- the Play page: the pack and the game, and what's between them --

/**
 * Where the pack is played. Linked: the pack and the instance as two blocks with an arrow between
 * them that says what's waiting, and the one thing to do now (update, review, play). Not linked: a
 * way into any launcher. Beside it the instance's own details and tools; below, other launchers.
 */
@Composable
fun PlayPage(
    details: PackDetails, s: PackFlowState, a: PackFlowActions,
    onInstanceSettings: (() -> Unit)?, onExportFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = AppTheme.extra
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        AttentionBanner(details, s, a, pillar = Pillar.PLAY)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xl), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                BridgeCard(details, s, a)
                // not linked yet, the card above already offers every launcher
                if (s.instanceName != null) SectionLabel(S.playSomewhere)
                if (s.instanceName != null) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = a.onInstallElsewhere) {
                        IconLabel(Icons.Monitor, S.addAnother)
                    }
                    TextLink(S.saveAs, onExportFile, icon = Icons.Upload, color = extra.muted,
                        modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
            if (s.instanceName != null) InstanceCard(s, a, onInstanceSettings, Modifier.width(300.dp))
        }
    }
}

@Composable
private fun BridgeCard(details: PackDetails, s: PackFlowState, a: PackFlowActions) {
    val extra = AppTheme.extra
    val inst = s.instanceName
    Column(Modifier.fillMaxWidth().panel().padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        if (inst == null) {
            Text(S.playPack, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp))
            Text(S.installLauncher,
                style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                BlockButton(onClick = a.onInstallElsewhere) { IconLabel(Icons.Play, S.addLauncher) }
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { Text(S.linkInstance) }
            }
            return@Column
        }
        val waiting = s.notInGame ?: 0
        val title = when {
            s.notInGame == null -> S.comparingDots(inst)
            waiting > 0 -> S.changesArent(waiting)
            s.onlyInGame > 0 -> S.wasChanged(inst)
            else -> S.readyPlay
        }
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp))
        // the pack ──▶ the game
        Row(verticalAlignment = Alignment.CenterVertically) {
            End(Modifier.weight(1f), { MorphlessAvatar(details) }, details.summary.name,
                S.projects(details.projects.size))
            val (label, tone) = when {
                s.notInGame == null -> S.comparing to SlotTone.QUIET
                waiting > 0 -> S.changesAenderungen(waiting) to SlotTone.GO
                s.onlyInGame > 0 -> S.made(s.onlyInGame) to SlotTone.WARN
                else -> S.upLower to SlotTone.QUIET
            }
            Column(Modifier.width(180.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = toneInk(tone))
                BridgeArrow(toneInk(tone), moving = tone != SlotTone.QUIET, backwards = tone == SlotTone.WARN)
            }
            End(Modifier.weight(1f), {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(Radii.sm)).background(extra.slot), contentAlignment = Alignment.Center) {
                    s.launcher?.let { LauncherLogo(it, 22.dp) } ?: AppIcon(Icons.Monitor, extra.muted, 18.dp)
                }
            }, inst, listOfNotNull(s.launcher?.displayName, s.instanceMc?.let { "Minecraft $it" }).joinToString(" · "))
        }
        s.loaderChange?.let { l ->
            Text(if (l.downgrade) S.instanceRuns(l.displayName, l.from, l.to)
                else S.instanceGets(l.displayName, l.to, l.from ?: "?"),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(extra.hairline))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(when {
                waiting > 0 -> S.replacedFiles
                s.onlyInGame > 0 -> S.takeThem
                else -> ""
            }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            when {
                s.notInGame == null -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                waiting > 0 -> {
                    a.onPlay?.let { play -> TextLink(S.playWithout, play, color = extra.muted) }
                    Spacer(Modifier.width(Spacing.sm))
                    BlockButton(onClick = a.onExport) { IconLabel(Icons.Download, S.updateCName(inst)) }
                }
                s.onlyInGame > 0 -> {
                    TextLink(S.updateAnyway, a.onExport, color = extra.muted)
                    Spacer(Modifier.width(Spacing.sm))
                    BlockButton(onClick = a.onTakeIntoPack) { Text(S.reviewAnsehen) }
                }
                else -> a.onPlay?.let { play -> BlockButton(onClick = play) { IconLabel(Icons.Play, S.playSpielen) } }
            }
        }
    }
}

@Composable
private fun MorphlessAvatar(details: PackDetails) = PackAvatar(details.summary.id.path, details.summary.name, size = 36.dp, corner = Radii.sm)

/** One end of the bridge: a small raised block with a picture, a name and a line under it. */
@Composable
private fun End(modifier: Modifier, picture: @Composable () -> Unit, title: String, line: String) {
    Row(modifier.panel(fill = AppTheme.extra.cardHover, corner = Radii.md).padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A pixel arrow of dashes. While something is waiting the dashes march along it, slowly, so it
 * reads as "on its way"; when there's nothing to move it stands still.
 */
@Composable
private fun BridgeArrow(color: Color, moving: Boolean, backwards: Boolean, width: Dp = 160.dp) {
    // the dashes march in whole pixel steps, a few per second: it reads as pixel art, and the window
    // only redraws on each step instead of 60 times a second
    var step by remember { mutableStateOf(0) }
    LaunchedEffect(moving) { while (moving) { kotlinx.coroutines.delay(150); step = (step + 1) % 6 } }
    val phase = if (moving) step / 6f else 0f
    Canvas(Modifier.size(width, 12.dp)) {
        val px = 2.dp.toPx()
        val dash = 4 * px; val gap = 2 * px; val step = dash + gap
        val head = 5 * px
        val y = size.height / 2 - px / 2
        val from = if (backwards) head else 0f
        val to = if (backwards) size.width else size.width - head
        val shift = (if (backwards) -phase else phase) * step
        var x = from - step + shift % step
        while (x < to) {
            val a = maxOf(x, from); val b = minOf(x + dash, to)
            if (b > a) drawRect(color, Offset(a, y), Size(b - a, px))
            x += step
        }
        // the head: a stepped triangle, pixel by pixel
        for (i in 0 until 4) {
            val h = (4 - i) * 2 * px - px
            val hx = if (backwards) head - (i + 1) * px - px else size.width - head + i * px + px
            drawRect(color, Offset(hx, size.height / 2 - h / 2), Size(px, h))
        }
    }
}

@Composable
private fun InstanceCard(s: PackFlowState, a: PackFlowActions, onInstanceSettings: (() -> Unit)?, modifier: Modifier) {
    val extra = AppTheme.extra
    SurfaceCard(modifier, title = S.instanceDiese, icon = Icons.Monitor, contentPadding = PaddingValues(vertical = Spacing.sm), spacing = 0.dp) {
        @Composable fun fact(k: String, v: String?) = v?.let {
            Row(Modifier.padding(horizontal = Spacing.lg, vertical = 2.dp)) {
                Text(k, Modifier.width(88.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        fact(S.launcher, s.launcher?.displayName)
        fact(S.name, s.instanceName)
        fact("Minecraft", s.instanceMc)
        fact(S.loader, s.instanceLoader)
        Spacer(Modifier.height(Spacing.sm))
        Box(Modifier.fillMaxWidth().height(1.dp).background(extra.hairline))
        Column(Modifier.padding(Spacing.xs)) {
            @Composable fun act(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
                ListRow(label, leading = { AppIcon(icon, extra.muted, 14.dp) }, onClick = onClick)
            act(Icons.FolderOpen, S.openInstanceFolder, a.onOpenInstanceFolder)
            onInstanceSettings?.let { act(Icons.Settings, S.instanceSettings, it) }
            act(Icons.RefreshCw, S.checkChanges, a.onCheckInstance)
            a.onDebug?.let { act(Icons.Bug, S.openDebugger, it) }
            act(Icons.Link2, S.linkDifferent, a.onLinkInstance)
        }
    }
}
