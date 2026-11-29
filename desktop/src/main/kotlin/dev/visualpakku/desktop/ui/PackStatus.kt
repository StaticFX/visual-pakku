package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloat
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * Where a pack stands, as two sides of one link:
 *
 *   [ Visual Pakku: what the pack tracks ]  ──▶  [ Launcher: what the instance has ]
 *
 * Vocabulary (no git words), with the linked instance as the subject on its side: "Has 12 mods
 * that aren't in the pack" (untracked) → Review; "Needs 7 changes from the pack" (pack ahead of
 * it) → Update instance. On the pack side: planned (the cart) → Review; unsaved (uncommitted) →
 * Save version; to upload / new (ahead / behind) → Sync.
 */
data class PackFlowState(
    val instanceName: String? = null,
    val launcher: dev.visualpakku.core.instances.LauncherKind? = null,
    val onlyInGame: Int = 0,
    /** Whether everything in [onlyInGame] is a mod (else: also resource packs or shaders). */
    val onlyInGameAreMods: Boolean = true,
    /** Files the instance is missing compared with the pack; null while comparing. */
    val notInGame: Int? = null,
    val planned: Int = 0,
    /** Problems the planned changes would cause. */
    val plannedProblems: Int = 0,
    val tracked: Boolean = false,
    val hasRemote: Boolean = false,
    val notSaved: Int = 0,
    val notShared: Int = 0,
    val incoming: Int = 0,
    val errors: Int = 0,
    val warnings: Int = 0,
    /** null: not checked yet. */
    val updates: Int? = null,
    /** Local files that can be linked to a platform project. */
    val linkable: Int = 0,
    /** The instance's own Minecraft version and loader, as the launcher has them. */
    val instanceMc: String? = null,
    val instanceLoader: String? = null,
    val instanceIcon: java.nio.file.Path? = null,
)

class PackFlowActions(
    val onLinkInstance: () -> Unit = {},
    val onCheckInstance: () -> Unit = {},
    val onTakeIntoPack: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onReviewPlanned: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onGetNew: () -> Unit = {},
    val onSetUpOnline: () -> Unit = {},
    val onOpenProblems: () -> Unit = {},
    val onOpenUpdates: () -> Unit = {},
    val onLinkSources: () -> Unit = {},
    val onOpenInstanceFolder: () -> Unit = {},
    val onInstallElsewhere: () -> Unit = {},
    /** Starts the game in the launcher; null hides the button. */
    val onPlay: (() -> Unit)? = null,
    /** The instance's settings page; null hides the gear. */
    val onInstanceSettings: (() -> Unit)? = null,
)

private enum class Tone { NORMAL, WARN, ERROR }

/** One open item: what, how many, what to do about it. */
private data class StatusItem(val text: String, val action: String, val onClick: () -> Unit, val tone: Tone = Tone.NORMAL)

/** The pack's open items in priority order: the first one is "the next thing to do". */
private fun packItems(s: PackFlowState, a: PackFlowActions): List<StatusItem> = buildList {
    if (s.errors > 0) add(StatusItem(trn(s.errors, "1 problem", "${s.errors} problems", "1 Problem", "${s.errors} Probleme") +
        (if (s.warnings > 0) trn(s.warnings, " · 1 warning", " · ${s.warnings} warnings", " · 1 Warnung", " · ${s.warnings} Warnungen") else ""),
        tr("Show problems", "Probleme zeigen"), a.onOpenProblems, Tone.ERROR))
    if (s.planned > 0) add(StatusItem(
        trn(s.planned, "1 planned change", "${s.planned} planned changes", "1 geplante Änderung", "${s.planned} geplante Änderungen") +
            (if (s.plannedProblems > 0) tr(" · would cause ${s.plannedProblems} problem(s)", " · würde ${s.plannedProblems} Problem(e) verursachen") else ""),
        tr("Review changes", "Änderungen prüfen"), a.onReviewPlanned, if (s.plannedProblems > 0) Tone.WARN else Tone.NORMAL))
    if (s.notSaved > 0) add(StatusItem(
        trn(s.notSaved, "1 unsaved change", "${s.notSaved} unsaved changes", "1 ungesicherte Änderung", "${s.notSaved} ungesicherte Änderungen"),
        tr("Save version", "Version sichern"), a.onSave))
    if (s.hasRemote && (s.incoming > 0 || s.notShared > 0)) add(StatusItem(
        listOfNotNull(
            s.notShared.takeIf { it > 0 }?.let { tr("↑$it to upload", "↑$it hochzuladen") },
            s.incoming.takeIf { it > 0 }?.let { tr("↓$it new online", "↓$it neu online") },
        ).joinToString(" · "),
        tr("Sync", "Abgleichen"), if (s.incoming > 0) a.onGetNew else a.onShare))
    if ((s.updates ?: 0) > 0) add(StatusItem(trn(s.updates!!, "1 mod update", "${s.updates} mod updates", "1 Mod-Update", "${s.updates} Mod-Updates"), tr("Show updates", "Updates zeigen"), a.onOpenUpdates))
    if (s.errors == 0 && s.warnings > 0) add(StatusItem(trn(s.warnings, "1 warning", "${s.warnings} warnings", "1 Warnung", "${s.warnings} Warnungen"), tr("Show warnings", "Warnungen zeigen"), a.onOpenProblems, Tone.WARN))
    if (s.linkable > 0) add(StatusItem(trn(s.linkable, "1 local file has a source", "${s.linkable} local files have a source", "1 lokale Datei hat eine Quelle", "${s.linkable} lokale Dateien haben eine Quelle"),
        tr("Link sources", "Quellen verknüpfen"), a.onLinkSources))
}

@Composable
private fun toneColor(t: Tone) = when (t) {
    Tone.NORMAL -> MaterialTheme.colorScheme.onSurface
    Tone.WARN -> AppTheme.extra.warning
    Tone.ERROR -> MaterialTheme.colorScheme.error
}

// -- the linked instance's state, in sentences about the instance --

private fun needsText(n: Int) = trn(n, "Needs 1 change from the pack", "Needs $n changes from the pack",
    "Braucht 1 Änderung aus dem Pack", "Braucht $n Änderungen aus dem Pack")

private fun extraText(n: Int, mods: Boolean) =
    if (mods) trn(n, "Has 1 mod that isn't in the pack", "Has $n mods that aren't in the pack",
        "Hat 1 Mod, der nicht im Pack ist", "Hat $n Mods, die nicht im Pack sind")
    else trn(n, "Has 1 file that isn't in the pack", "Has $n files that aren't in the pack",
        "Hat 1 Datei, die nicht im Pack ist", "Hat $n Dateien, die nicht im Pack sind")

// -- the header: pack card ──▶ instance card --

/** The pack card's own visible actions. */
class PackCardActions(
    val onSettings: () -> Unit,
    val onChangeIcon: () -> Unit,
    val onCheckUpdates: () -> Unit,
    val onExportFile: () -> Unit,
    val onOpenFolder: () -> Unit,
)

/**
 * The top of a pack: left what Visual Pakku tracks, right how it looks in the launcher, the link
 * between them updates the instance.
 */
@Composable
fun LinkedHeader(details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions) {
    // the two cards keep a readable width instead of stretching across wide windows
    // cards at the left and right edge, the cable with its animation across the middle;
    // equal heights without intrinsics, so buttons can wrap onto a second line
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        val gap = 88.dp.roundToPx()
        val cardW = (c.maxWidth - gap) / 2
        val loose = androidx.compose.ui.unit.Constraints(minWidth = cardW, maxWidth = cardW)
        val h = maxOf(
            subcompose("m1") { PackSide(details, s, a, pack, Modifier) }.first().measure(loose).height,
            subcompose("m2") { InstanceSide(s, a, details, Modifier) }.first().measure(loose).height,
        )
        val fixed = androidx.compose.ui.unit.Constraints.fixed(cardW, h)
        val left = subcompose("left") { PackSide(details, s, a, pack, Modifier.fillMaxSize()) }.first().measure(fixed)
        val right = subcompose("right") { InstanceSide(s, a, details, Modifier.fillMaxSize()) }.first().measure(fixed)
        val link = subcompose("link") { LinkConnector(s, a) }.first().measure(androidx.compose.ui.unit.Constraints.fixed(gap, h))
        layout(cardW * 2 + gap, h) {
            left.place(0, 0); link.place(cardW, 0); right.place(cardW + gap, 0)
        }
    }
}

/** "■ GDLAUNCHER ……… ⚙": what the card is about, its settings as an icon top right. */
@Composable
private fun CardTop(text: String, lead: @Composable () -> Unit, settingsTip: String, onSettings: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lead()
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted, letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        onSettings?.let { Box(Modifier.offset(x = 6.dp)) { IconAction(Icons.Settings, settingsTip, onClick = it) } }
    }
}

private val CardPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)

@Composable
private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            .padding(CardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

/** Picture, name and facts in one compact row. */
@Composable
private fun Identity(picture: @Composable () -> Unit, name: String, version: String?, facts: String, factsColor: Color = AppTheme.extra.muted) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                version?.let { Text(it, color = AppTheme.extra.muted, style = MaterialTheme.typography.bodySmall) }
            }
            Text(facts, style = MaterialTheme.typography.bodySmall, color = factsColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One piece of a state line. */
private data class Part(val text: String, val tone: Tone = Tone.NORMAL, val ok: Boolean = false, val onClick: (() -> Unit)? = null)

/** The state in one line: "● 1 problem · 4 planned changes · 2 unsaved changes", each piece clickable. */
@Composable
private fun StateRow(parts: List<Part>) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        val first = parts.firstOrNull()
        Box(Modifier.width(18.dp), contentAlignment = Alignment.CenterStart) {
            if (first?.ok == true) AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp)
            else Box(Modifier.size(6.dp).clip(CircleShape).background(first?.let { if (it.tone == Tone.NORMAL) extra.pending else toneColor(it.tone) } ?: extra.subtle))
        }
        val shown = parts.take(2)
        shown.forEachIndexed { i, p ->
            if (i > 0) Text("  ·  ", style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            Text(p.text, style = MaterialTheme.typography.bodyMedium, color = if (p.ok) extra.muted else toneColor(p.tone), maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = i == shown.lastIndex && parts.size <= 2).clip(MaterialTheme.shapes.extraSmall)
                    .then(if (p.onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = p.onClick) else Modifier))
        }
        if (parts.size > 2) {
            val more = parts.drop(2)
            WithTooltip(more.joinToString("\n") { it.text }) {
                Text(tr("  ·  +${more.size} more", "  ·  +${more.size} weitere"), style = MaterialTheme.typography.bodyMedium, color = extra.muted, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PackSide(details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions, modifier: Modifier) {
    val sum = details.summary
    val items = packItems(s, a)
    Card(modifier) {
        CardTop("Visual Pakku", lead = { AppLogoIcon(14.dp) }, tr("Pack settings", "Pack-Einstellungen"), pack.onSettings)
        Identity(
            picture = {
                WithTooltip(tr("Change icon", "Icon ändern")) {
                    Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(8.dp)).clickable(onClick = pack.onChangeIcon)) { PackAvatar(sum.id.path, sum.name, size = 36.dp, corner = 8.dp) }
                }
            },
            name = sum.name, version = sum.version.takeIf { it.isNotBlank() }?.let { "v$it" },
            facts = (sum.mcVersions.map { "Minecraft $it" } + sum.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString("  ·  "),
        )
        val mods = details.projects.count { it.kind == dev.visualpakku.core.model.ProjectKind.MOD }
        val parts = buildList {
            items.forEach { add(Part(it.text, it.tone, onClick = it.onClick)) }
            if (isEmpty()) add(Part(
                trn(mods, "1 mod", "$mods mods", "1 Mod", "$mods Mods") + " · " + when {
                    !s.tracked -> tr("no saved versions yet", "noch keine gesicherten Versionen")
                    s.hasRemote -> tr("saved and online", "gesichert und online")
                    else -> tr("all saved", "alles gesichert")
                } + tr(" · no problems", " · keine Probleme"),
                ok = s.tracked, onClick = if (!s.tracked) a.onSetUpOnline else a.onOpenProblems))
        }
        StateRow(parts)
        CardButtons {
            items.firstOrNull()?.let { next -> BlockButton(variant = BlockVariant.Secondary, onClick = next.onClick) { Text(next.action) } }
            QuietButton(Icons.RefreshCw, tr("Check for updates", "Nach Updates suchen"), pack.onCheckUpdates)
            QuietButton(Icons.Upload, tr("Export file", "Als Datei exportieren"), pack.onExportFile)
            QuietButton(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), pack.onOpenFolder)
        }
    }
}

/**
 * The cable between the two cards: a line with pixels running along it from the pack to the
 * instance (green: matches, amber: behind, with the count in the middle; a click updates). Dim
 * and still when not linked.
 */
@Composable
private fun LinkConnector(s: PackFlowState, a: PackFlowActions) {
    val extra = AppTheme.extra
    val linked = s.instanceName != null
    val behind = (s.notInGame ?: 0) > 0
    val color = when { !linked -> extra.subtle; behind -> extra.pending; else -> MaterialTheme.colorScheme.primary }
    val t = androidx.compose.animation.core.rememberInfiniteTransition()
    val flow by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(1400, easing = androidx.compose.animation.core.LinearEasing)))
    val tip = when {
        !linked -> tr("Not linked to a launcher instance", "Mit keiner Launcher-Instanz verknüpft")
        behind -> tr("Update instance", "Instanz aktualisieren")
        s.notInGame == null -> tr("Comparing …", "Vergleiche …")
        else -> tr("The instance matches the pack", "Die Instanz entspricht dem Pack")
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // the tour's account links: dim pixels while not linked, bright packets running when linked
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2
            val steps = 12
            for (k in 0..steps) {
                val f = k / steps.toFloat()
                val x = size.width * f
                if (linked) {
                    val phase = ((f - flow) % 0.25f + 0.25f) % 0.25f
                    val alpha = if (phase < 0.06f) 1f else 0.25f
                    drawRect(color.copy(alpha = alpha), androidx.compose.ui.geometry.Offset(x - 3f, cy - 3f), androidx.compose.ui.geometry.Size(6f, 6f))
                } else if (k % 2 == 0) drawRect(color.copy(alpha = 0.5f), androidx.compose.ui.geometry.Offset(x - 2f, cy - 2f), androidx.compose.ui.geometry.Size(4f, 4f))
            }
        }
        WithTooltip(tip) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.background)
                    .border(1.dp, color.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                    .then(if (behind) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = a.onExport) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (behind) Text("${s.notInGame}", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
                else AppIcon(if (linked) Icons.ArrowRight else Icons.Link2, color, 14.dp)
            }
        }
    }
}

@Composable
private fun InstanceSide(s: PackFlowState, a: PackFlowActions, details: PackDetails, modifier: Modifier) {
    val extra = AppTheme.extra
    if (s.instanceName == null) {
        // not linked: an empty slot that says what goes here
        val outline = MaterialTheme.colorScheme.outline
        Column(modifier.drawBehindDashed(outline).padding(CardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardTop(tr("Launcher", "Launcher"), lead = { AppIcon(Icons.Monitor, extra.muted, 14.dp) }, "", null)
            Text(tr("Not linked to a launcher instance", "Mit keiner Launcher-Instanz verknüpft"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Link the instance you play this pack in. Visual Pakku then shows what it's missing and keeps it up to date.",
                "Verknüpfe die Instanz, in der du das Pack spielst. Visual Pakku zeigt dann, was ihr fehlt, und hält sie aktuell."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { IconLabel(Icons.Link2, tr("Link instance…", "Instanz verknüpfen…")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onInstallElsewhere) { IconLabel(Icons.Download, tr("Install in a launcher…", "In einem Launcher installieren…")) }
            }
        }
        return
    }
    val launcher = s.launcher
    val needs = s.notInGame
    Box(modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)) {
    // settings in the top-right corner of the whole card, above Play
    a.onInstanceSettings?.let { Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) { IconAction(Icons.Settings, tr("Instance settings", "Instanz-Einstellungen"), onClick = it) } }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(CardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardTop(launcher?.displayName ?: tr("Launcher", "Launcher"), lead = { launcher?.let { LauncherLogo(it, 14.dp) } }, "", null)
            val facts = listOfNotNull(s.instanceMc?.let { "Minecraft $it" }, s.instanceLoader).joinToString("  ·  ")
            val packMc = details.summary.mcVersions.firstOrNull()
            val mismatch = s.instanceMc != null && packMc != null && s.instanceMc != packMc
            Identity(
                picture = { LocalImageIcon(s.instanceIcon, s.instanceName, 36.dp, 8.dp) },
                name = s.instanceName, version = null,
                facts = if (mismatch) tr("$facts · the pack is for $packMc", "$facts · das Pack ist für $packMc") else facts.ifEmpty { tr("Linked instance", "Verknüpfte Instanz") },
                factsColor = if (mismatch) extra.warning else extra.muted,
            )
            StateRow(buildList {
                when {
                    needs == null -> add(Part(tr("Comparing with the pack …", "Vergleiche mit dem Pack …")))
                    needs > 0 -> add(Part(needsText(needs), onClick = a.onExport))
                }
                if (s.onlyInGame > 0) add(Part(extraText(s.onlyInGame, s.onlyInGameAreMods), Tone.WARN, onClick = a.onTakeIntoPack))
                if (isEmpty()) add(Part(tr("Matches the pack", "Entspricht dem Pack"), ok = true))
            })
            CardButtons {
                if ((needs ?: 0) > 0) BlockButton(variant = BlockVariant.Secondary, onClick = a.onExport) { IconLabel(Icons.Download, tr("Update instance", "Instanz aktualisieren")) }
                QuietButton(Icons.ListChecks, tr("Compare", "Vergleichen"), a.onCheckInstance)
                QuietButton(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), a.onOpenInstanceFolder)
            }
        }
        // the main thing to do with an instance: big, on the right
        a.onPlay?.let { play ->
            Box(Modifier.fillMaxHeight().padding(end = 14.dp, start = 4.dp), contentAlignment = Alignment.Center) {
                BlockButton(onClick = play, modifier = Modifier.height(56.dp), horizontalPadding = 22.dp,
                    variant = if ((needs ?: 0) > 0) BlockVariant.Secondary else BlockVariant.Primary) {
                    AppIcon(Icons.Play, size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Play", "Spielen"), style = dev.visualpakku.desktop.theme.PixelLabel.copy(fontSize = 18.sp))
                }
            }
        }
    }
    }
}

/** A card's buttons; they wrap onto a second line in narrow windows. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CardButtons(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** A written-out secondary action: a block button with its border, like the others. */
@Composable
private fun QuietButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    BlockButton(variant = BlockVariant.Secondary, onClick = onClick) { IconLabel(icon, label) }
}

/** A dashed rounded outline: the empty slot for an instance. */
private fun Modifier.drawBehindDashed(color: Color) = this.drawBehind {
    val r = 12.dp.toPx()
    drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
}
