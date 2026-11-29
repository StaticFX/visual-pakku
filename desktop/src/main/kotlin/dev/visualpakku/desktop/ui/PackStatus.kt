package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** The three ways to show a pack's status (drafts to compare; B is the default). */
enum class StatusStyle { LINE, RAIL, BUTTONS }

/**
 * Everything about where a pack stands, in one place:
 *
 *   linked instance ⇄ pack ← planned → versions (local history) ⇄ online (GitHub)
 *
 * Vocabulary (no git words), with the linked instance as the subject: "Has 12 mods that aren't in the
 * pack" (untracked) → Review; "Needs 7 changes from the pack" (pack ahead of it) → Update instance; planned (the cart) → Review; unsaved (uncommitted) → Save
 * version; to upload / new (ahead / behind) → Sync.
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
)

private enum class Tone { NORMAL, WARN, ERROR }

/** One open item: what, how many, what to do about it. */
private data class StatusItem(val text: String, val action: String, val onClick: () -> Unit, val tone: Tone = Tone.NORMAL)

/** Open items in priority order: the first one is "the next thing to do". */
private fun items(s: PackFlowState, a: PackFlowActions): List<StatusItem> = buildList {
    if (s.errors > 0) add(StatusItem(trn(s.errors, "1 problem", "${s.errors} problems", "1 Problem", "${s.errors} Probleme"), tr("Show", "Zeigen"), a.onOpenProblems, Tone.ERROR))
    if (s.planned > 0) add(StatusItem(
        trn(s.planned, "1 planned", "${s.planned} planned", "1 geplant", "${s.planned} geplant") +
            (if (s.plannedProblems > 0) tr(" · would cause ${s.plannedProblems} problem(s)", " · würde ${s.plannedProblems} Problem(e) verursachen") else ""),
        tr("Review", "Prüfen"), a.onReviewPlanned, if (s.plannedProblems > 0) Tone.WARN else Tone.NORMAL))
    if (s.notSaved > 0) add(StatusItem(
        trn(s.notSaved, "1 unsaved", "${s.notSaved} unsaved", "1 nicht gesichert", "${s.notSaved} nicht gesichert"),
        tr("Save version", "Version sichern"), a.onSave))
    if (s.hasRemote && (s.incoming > 0 || s.notShared > 0)) add(StatusItem(
        listOfNotNull(
            s.notShared.takeIf { it > 0 }?.let { tr("↑$it to upload", "↑$it hochzuladen") },
            s.incoming.takeIf { it > 0 }?.let { tr("↓$it new", "↓$it neu") },
        ).joinToString(" · "),
        tr("Sync", "Abgleichen"), if (s.incoming > 0) a.onGetNew else a.onShare))
    if ((s.updates ?: 0) > 0) add(StatusItem(trn(s.updates!!, "1 update", "${s.updates} updates", "1 Update", "${s.updates} Updates"), tr("Review", "Ansehen"), a.onOpenUpdates))
    if (s.warnings > 0) add(StatusItem(trn(s.warnings, "1 warning", "${s.warnings} warnings", "1 Warnung", "${s.warnings} Warnungen"), tr("Show", "Zeigen"), a.onOpenProblems, Tone.WARN))
    if (s.linkable > 0) add(StatusItem(trn(s.linkable, "1 local file has a source", "${s.linkable} local files have a source", "1 lokale Datei hat eine Quelle", "${s.linkable} lokale Dateien haben eine Quelle"),
        tr("Link", "Verknüpfen"), a.onLinkSources))
}

// -- the linked instance's state, in sentences about the instance --

/** "Needs 7 changes from the pack": the pack has things the instance doesn't have yet. */
private fun needsText(n: Int) = trn(n, "Needs 1 change from the pack", "Needs $n changes from the pack",
    "Braucht 1 Änderung aus dem Pack", "Braucht $n Änderungen aus dem Pack")

/** "Has 12 mods that aren't in the pack": installed in the launcher, not part of the pack. */
private fun extraText(n: Int, mods: Boolean) =
    if (mods) trn(n, "Has 1 mod that isn't in the pack", "Has $n mods that aren't in the pack",
        "Hat 1 Mod, der nicht im Pack ist", "Hat $n Mods, die nicht im Pack sind")
    else trn(n, "Has 1 file that isn't in the pack", "Has $n files that aren't in the pack",
        "Hat 1 Datei, die nicht im Pack ist", "Hat $n Dateien, die nicht im Pack sind")

private fun matchesText() = tr("Matches the pack", "Entspricht dem Pack")
private fun comparingText() = tr("Comparing with the pack …", "Vergleiche mit dem Pack …")

@Composable
private fun toneColor(t: Tone) = when (t) {
    Tone.NORMAL -> MaterialTheme.colorScheme.onSurface
    Tone.WARN -> AppTheme.extra.warning
    Tone.ERROR -> MaterialTheme.colorScheme.error
}

// -- the linked instance: one chip, the same menu everywhere --

/** "■ GDLauncher  Willy Brandtmeister ▾" with Update / Check / Open folder / Change. */
@Composable
fun InstanceChip(s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand)
                .clickable { if (s.instanceName == null) a.onLinkInstance() else open = true }.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (s.launcher != null) Box(Modifier.size(10.dp).clip(MaterialTheme.shapes.extraSmall).background(launcherColor(s.launcher)))
            else AppIcon(Icons.Link2, extra.muted, 14.dp)
            if (s.instanceName == null) Text(tr("Not linked to a launcher", "Mit keinem Launcher verknüpft"), style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            else {
                s.launcher?.let { Text(it.displayName.substringBefore(' '), style = MaterialTheme.typography.bodyMedium, color = extra.muted, maxLines = 1) }
                Text(s.instanceName, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp))
                AppIcon(Icons.ChevronDown, extra.muted, 12.dp)
            }
        }
        DropdownMenu(open, { open = false }) {
            @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { AppIcon(icon, size = 16.dp) }, onClick = { open = false; onClick() })
            item(Icons.Download, tr("Update instance", "Instanz aktualisieren"), a.onExport)
            item(Icons.ListChecks, tr("Check instance…", "Instanz prüfen…"), a.onCheckInstance)
            item(Icons.FolderOpen, tr("Open instance folder", "Instanz-Ordner öffnen"), a.onOpenInstanceFolder)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Link2, tr("Change linked instance…", "Andere Instanz verknüpfen…"), a.onLinkInstance)
            item(Icons.Monitor, tr("Install in another launcher…", "In einem anderen Launcher installieren…"), a.onInstallElsewhere)
        }
    }
}

// -- Direction B: one status line (+ drawer with the whole picture) --

@Composable
fun StatusLine(s: PackFlowState, a: PackFlowActions, onOpenDrawer: () -> Unit, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    val list = items(s, a)
    Column(modifier) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        // 1. the linked instance: where the pack is played, and how it compares
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            InstanceChip(s, a)
            Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(18.dp).background(MaterialTheme.colorScheme.outline))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val needs = s.notInGame
                val parts = buildList {
                    if (s.instanceName == null) add(tr("Link it to play this pack and keep the game up to date", "Verknüpfe ihn, um das Pack zu spielen und aktuell zu halten") to Tone.NORMAL)
                    else {
                        if (needs == null) add(comparingText() to Tone.NORMAL) else if (needs > 0) add(needsText(needs) to Tone.NORMAL)
                        if (s.onlyInGame > 0) add(extraText(s.onlyInGame, s.onlyInGameAreMods) to Tone.WARN)
                    }
                }
                if (parts.isEmpty()) {
                    AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(matchesText(), style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                } else parts.forEachIndexed { i, (text, tone) ->
                    if (i > 0) Text("  ·  ", color = extra.subtle, style = MaterialTheme.typography.bodyMedium)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (s.instanceName == null) extra.muted else toneColor(tone),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            when {
                s.instanceName == null -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { Text(tr("Link instance…", "Instanz verknüpfen…")) }
                else -> {
                    if (s.onlyInGame > 0) TextButton(onClick = a.onTakeIntoPack) { Text(tr("Review…", "Ansehen…"), style = MaterialTheme.typography.labelLarge) }
                    if ((s.notInGame ?: 0) > 0) BlockButton(variant = BlockVariant.Secondary, onClick = a.onExport) { Text(tr("Update instance", "Instanz aktualisieren")) }
                }
            }
            Spacer(Modifier.width(4.dp))
            IconAction(Icons.ChevronRight, tr("Pack status", "Pack-Status"), onClick = onOpenDrawer)
        }
        // 2. the pack itself, only while something is open
        if (list.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Pack", "Pack"), style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(18.dp).background(MaterialTheme.colorScheme.outline))
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    list.take(4).forEachIndexed { i, item ->
                        if (i > 0) Text("  ·  ", color = extra.subtle, style = MaterialTheme.typography.bodyMedium)
                        Text(item.text, style = MaterialTheme.typography.bodyMedium, color = toneColor(item.tone), maxLines = 1,
                            modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = item.onClick))
                    }
                    if (list.size > 4) Text(tr("  ·  +${list.size - 4} more", "  ·  +${list.size - 4} weitere"), style = MaterialTheme.typography.bodyMedium, color = extra.muted,
                        modifier = Modifier.clickable(onClick = onOpenDrawer))
                }
                val next = list.first()
                BlockButton(variant = BlockVariant.Secondary, onClick = next.onClick) { Text(next.action) }
                Spacer(Modifier.width(40.dp))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

/** The whole picture, top to bottom in the order changes travel. Used by the drawer (B) and the rail (A). */
@Composable
fun StatusPipeline(s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier, compactWhenClean: Boolean = true) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Section(tr("Launcher instance", "Launcher-Instanz"), clean = s.instanceName != null && (s.notInGame ?: 0) == 0 && s.onlyInGame == 0, compactWhenClean,
            cleanText = matchesText().lowercase(), alwaysShow = true) {
            InstanceChip(s, a, Modifier.offset(x = (-6).dp))
            if (s.instanceName == null) Line(null, tr("Link instance…", "Instanz verknüpfen…"), a.onLinkInstance, primary = true)
            else {
                when (val n = s.notInGame) {
                    null -> Line(comparingText(), null, {})
                    0 -> {}
                    else -> Line(needsText(n), tr("Update instance", "Instanz aktualisieren"), a.onExport)
                }
                if (s.onlyInGame > 0) Line(extraText(s.onlyInGame, s.onlyInGameAreMods), tr("Review…", "Ansehen…"), a.onTakeIntoPack, Tone.WARN)
                TextButton(onClick = a.onCheckInstance, contentPadding = PaddingValues(0.dp)) { Text(tr("Check instance…", "Instanz prüfen…"), style = MaterialTheme.typography.bodySmall) }
            }
        }
        Arrow()
        Section(tr("Planned", "Geplant"), clean = s.planned == 0, compactWhenClean, cleanText = tr("nothing planned", "nichts geplant")) {
            Line(trn(s.planned, "1 change", "${s.planned} changes", "1 Änderung", "${s.planned} Änderungen") +
                (if (s.plannedProblems > 0) tr(" · would cause ${s.plannedProblems} problem(s)", " · würde ${s.plannedProblems} Problem(e) verursachen") else ""),
                tr("Review", "Prüfen"), a.onReviewPlanned, if (s.plannedProblems > 0) Tone.WARN else Tone.NORMAL)
        }
        Arrow()
        Section(tr("Versions", "Versionen"), clean = s.tracked && s.notSaved == 0, compactWhenClean, cleanText = tr("all saved", "alles gesichert")) {
            if (!s.tracked) Line(tr("No versions yet", "Noch keine Versionen"), tr("Put online…", "Online stellen…"), a.onSetUpOnline)
            else Line(trn(s.notSaved, "1 unsaved change", "${s.notSaved} unsaved changes", "1 nicht gesicherte Änderung", "${s.notSaved} nicht gesicherte Änderungen"),
                tr("Save version", "Version sichern"), a.onSave)
        }
        Arrow(both = true)
        Section(tr("Online", "Online") + if (s.hasRemote) " · GitHub" else "", clean = s.hasRemote && s.notShared == 0 && s.incoming == 0, compactWhenClean,
            cleanText = tr("in sync", "abgeglichen")) {
            if (!s.hasRemote) Line(tr("Not online", "Nicht online"), tr("Put online…", "Online stellen…"), a.onSetUpOnline)
            else Line(listOfNotNull(
                s.notShared.takeIf { it > 0 }?.let { tr("↑$it to upload", "↑$it hochzuladen") },
                s.incoming.takeIf { it > 0 }?.let { tr("↓$it new", "↓$it neu") },
            ).joinToString(" · "), tr("Sync", "Abgleichen"), if (s.incoming > 0) a.onGetNew else a.onShare)
        }
        // pack-wide things that aren't on the way to the instance or GitHub
        val extras = buildList {
            if (s.errors + s.warnings > 0) add(Triple(trn(s.errors + s.warnings, "1 problem", "${s.errors + s.warnings} problems", "1 Problem", "${s.errors + s.warnings} Probleme"),
                tr("Show", "Zeigen") to a.onOpenProblems, if (s.errors > 0) Tone.ERROR else Tone.WARN))
            if ((s.updates ?: 0) > 0) add(Triple(trn(s.updates!!, "1 update", "${s.updates} updates", "1 Update", "${s.updates} Updates"), tr("Review", "Ansehen") to a.onOpenUpdates, Tone.NORMAL))
            if (s.linkable > 0) add(Triple(trn(s.linkable, "1 local file has a source", "${s.linkable} local files have a source", "1 lokale Datei hat eine Quelle", "${s.linkable} lokale Dateien haben eine Quelle"),
                tr("Link", "Verknüpfen") to a.onLinkSources, Tone.NORMAL))
        }
        if (extras.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(6.dp))
            extras.forEach { (text, act, tone) -> Line(text, act.first, act.second, tone) }
        }
    }
}

@Composable
private fun Section(title: String, clean: Boolean, compactWhenClean: Boolean, cleanText: String, alwaysShow: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = extra.muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (clean) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 12.dp)
                Text(cleanText, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
        if (!clean || !compactWhenClean || alwaysShow) content()
    }
}

@Composable
private fun Line(text: String?, action: String?, onClick: () -> Unit, tone: Tone = Tone.NORMAL, primary: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = toneColor(tone), modifier = Modifier.weight(1f)) } ?: Spacer(Modifier.weight(1f))
        action?.let {
            if (primary) BlockButton(onClick = onClick) { Text(it) }
            else TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(it, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** The direction changes travel between two sections. */
@Composable
private fun Arrow(both: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(if (both) Icons.RefreshCw else Icons.ChevronDown, AppTheme.extra.subtle, 12.dp)
    }
}

/** Direction B's drawer: the pipeline from the right, over the content. */
@Composable
fun StatusDrawer(open: Boolean, s: PackFlowState, a: PackFlowActions, onClose: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(open, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f))
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        androidx.compose.animation.AnimatedVisibility(open,
            enter = androidx.compose.animation.slideInHorizontally { it }, exit = androidx.compose.animation.slideOutHorizontally { it }) {
            Column(Modifier.width(400.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Pack status", "Pack-Status"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
                }
                Spacer(Modifier.height(10.dp))
                StatusPipeline(s, a, compactWhenClean = false)
            }
        }
    }
}

// -- Direction A: the status rail --

@Composable
fun StatusRail(s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier) {
    Row(modifier) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
        Column(Modifier.width(272.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(tr("Status", "Status"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            StatusPipeline(s, a)
        }
    }
}

// -- Direction C: two smart buttons --

/** The instance button and the versions button; their labels carry the state. */
@Composable
fun SmartButtons(s: PackFlowState, a: PackFlowActions) {
    val n = s.notInGame ?: 0
    // instance
    when {
        s.instanceName == null -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { IconLabel(Icons.Link2, tr("Link instance", "Instanz verknüpfen")) }
        n > 0 -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onExport) { IconLabel(Icons.Download, tr("Update instance · $n", "Instanz aktualisieren · $n")) }
        else -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onCheckInstance) {
            IconLabel(Icons.Check, tr("Instance", "Instanz"))
            if (s.onlyInGame > 0) { Spacer(Modifier.width(6.dp)); Box(Modifier.size(7.dp).clip(CircleShape).background(AppTheme.extra.warning)) }
        }
    }
    // versions
    when {
        !s.tracked || !s.hasRemote && s.notSaved == 0 -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onSetUpOnline) { IconLabel(Icons.Upload, tr("Put online…", "Online stellen…")) }
        s.notSaved > 0 -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onSave) { IconLabel(Icons.GitCommitHorizontal, tr("Save version · ${s.notSaved}", "Version sichern · ${s.notSaved}")) }
        s.incoming > 0 || s.notShared > 0 -> BlockButton(variant = BlockVariant.Secondary, onClick = if (s.incoming > 0) a.onGetNew else a.onShare) {
            IconLabel(Icons.RefreshCw, listOfNotNull(tr("Sync", "Abgleichen"), s.notShared.takeIf { it > 0 }?.let { "↑$it" }, s.incoming.takeIf { it > 0 }?.let { "↓$it" }).joinToString(" "))
        }
        else -> BlockButton(variant = BlockVariant.Secondary, onClick = a.onSave) { IconLabel(Icons.Check, tr("Saved", "Gesichert")) }
    }
}

/** Direction C: a bar only while something is planned (the only primary button then). */
@Composable
fun PlannedBar(s: PackFlowState, a: PackFlowActions) {
    if (s.planned == 0 && s.errors == 0) return
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val text = listOfNotNull(
            s.planned.takeIf { it > 0 }?.let { trn(it, "1 planned change", "$it planned changes", "1 geplante Änderung", "$it geplante Änderungen") },
            s.plannedProblems.takeIf { it > 0 }?.let { tr("would cause $it problem(s)", "würde $it Problem(e) verursachen") },
            s.errors.takeIf { it > 0 }?.let { trn(it, "1 problem in the pack", "$it problems in the pack", "1 Problem im Pack", "$it Probleme im Pack") },
        ).joinToString(" · ")
        Text(text, Modifier.weight(1f), color = if (s.plannedProblems > 0 || s.errors > 0) extra.warning else MaterialTheme.colorScheme.onSurface)
        if (s.errors > 0) TextButton(onClick = a.onOpenProblems) { Text(tr("Problems", "Probleme")) }
        if (s.planned > 0) BlockButton(onClick = a.onReviewPlanned) { Text(tr("Review & apply", "Prüfen & anwenden")) }
    }
}
