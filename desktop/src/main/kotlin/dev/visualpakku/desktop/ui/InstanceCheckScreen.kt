package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.sync.CheckState
import dev.visualpakku.core.sync.InstanceCheckReport
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.AdoptState
import dev.visualpakku.desktop.state.CheckStep
import dev.visualpakku.desktop.state.InstanceCheckViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** One row of the git-like list. */
private data class Row(
    /** Selection key: the pack file's path, or the instance file's path for untracked ones. */
    val key: String,
    val title: String,
    val file: String,
    val group: Group,
    val hint: String? = null,
    val needsBrowser: Boolean = false,
)

private enum class Group { MISSING, CHANGED, UNTRACKED, DISABLED }

private fun rows(r: InstanceCheckReport): Map<Group, List<Row>> = buildMap {
    put(Group.MISSING, r.of(CheckState.MISSING).map { Row(it.relPath, it.label, it.relPath.substringAfterLast('/'), Group.MISSING, needsBrowser = it.needsBrowser) })
    put(Group.CHANGED, (r.of(CheckState.OTHER_VERSION) + r.of(CheckState.DIFFERENT)).map {
        Row(it.relPath, it.label, it.relPath.substringAfterLast('/'), Group.CHANGED,
            hint = it.otherFile?.let { o -> tr("has $o", "hat $o") } ?: tr("different content", "anderer Inhalt"))
    })
    put(Group.UNTRACKED, r.extra.map { p ->
        Row(p, p.substringAfterLast('/').removeSuffix(".disabled"), p.substringAfterLast('/'), Group.UNTRACKED,
            hint = if (p.endsWith(".disabled")) tr("disabled", "deaktiviert") else null)
    })
    put(Group.DISABLED, r.of(CheckState.DISABLED).map { Row(it.relPath, it.label, it.relPath.substringAfterLast('/') + ".disabled", Group.DISABLED) })
}

/**
 * The instance check as a full screen, like `git status`: the instance is the working tree, the pack
 * the reference. Files are grouped (missing, changed, untracked, disabled), selectable, and the panel
 * on the right acts on the selection.
 */
@Composable
fun InstanceCheckScreen(
    vm: InstanceCheckViewModel, window: java.awt.Frame?,
    onFix: (GameInstance) -> Unit, onReveal: (java.nio.file.Path) -> Unit, onReview: () -> Unit, onClose: () -> Unit,
    /** Make this instance the pack's game instance (what export and the pack's status refer to). */
    onLink: (GameInstance) -> Unit = {},
) {
    val extra = AppTheme.extra
    val step by vm.step.collectAsState()
    @Suppress("UNUSED_VARIABLE") val linkVersion by vm.linkVersion.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        val done = step as? CheckStep.Done
        ScreenHeader(vm.pack.name, onClose, tr("Instance check", "Instanz prüfen"),
            context = {
                done?.instance?.let { inst ->
                    // the instance often has the pack's name: then the launcher chip says enough
                    if (!inst.name.equals(vm.pack.name, ignoreCase = true))
                        Text(inst.name, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.alignByBaseline().weight(1f, fill = false))
                    Box(Modifier.alignByBaseline()) { LauncherChip(inst.launcher) }
                }
            },
            actions = {
                done?.instance?.let { inst ->
                    if (vm.isLinked(inst)) Row(Modifier.alignByBaseline(), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Icons.Link2, extra.muted, 14.dp); Spacer(Modifier.width(6.dp))
                        Text(tr("Linked to this pack", "Mit diesem Pack verknüpft"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    else TextButton(onClick = { vm.markLinked(inst); onLink(inst) }, modifier = Modifier.alignByBaseline()) { IconLabel(Icons.Link2, tr("Link to this pack", "Mit diesem Pack verknüpfen")) }
                    Box(Modifier.alignByBaseline()) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = vm::recheck) { IconLabel(Icons.RefreshCw, tr("Check again", "Neu prüfen")) }
                    }
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        when (val s = step) {
            is CheckStep.Choose -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Which instance should be compared with ${vm.pack.name}?", "Welche Instanz soll mit ${vm.pack.name} verglichen werden?"), color = extra.muted)
                    InstanceChooser(vm, s.instances, window)
                }
            }
            is CheckStep.Checking -> CheckingAnimation(s.instance, tr("Checking every file in ${s.instance.name} …", "Prüfe jede Datei in ${s.instance.name} …"))
            is CheckStep.Failed -> WarningText(s.message, color = MaterialTheme.colorScheme.error)
            is CheckStep.Done -> Workspace(vm, s.instance, s.report, onFix, onReveal, onReview)
        }
    }
}

@Composable
private fun Workspace(
    vm: InstanceCheckViewModel, instance: GameInstance, report: InstanceCheckReport,
    onFix: (GameInstance) -> Unit, onReveal: (java.nio.file.Path) -> Unit, onReview: () -> Unit,
) {
    val extra = AppTheme.extra
    val selected by vm.selected.collectAsState()
    val focused by vm.focused.collectAsState()
    val adopted by vm.adopted.collectAsState()
    val groups = remember(report) { rows(report) }
    val all = groups.values.flatten()
    val colors = mapOf(
        Group.MISSING to MaterialTheme.colorScheme.error, Group.CHANGED to extra.warning,
        Group.UNTRACKED to MaterialTheme.colorScheme.secondary, Group.DISABLED to extra.muted,
    )
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Summary(instance, report, onReveal, vm.pack.loaders.firstOrNull())
            // the same mod twice in the mods folder: name both files, so it's clear which to remove
            report.duplicates.forEach { d ->
                WarningText(tr("Installed twice: ${d.files.joinToString(" and ") { it.substringAfterLast('/') }} (both contain \"${d.modId}\"). Remove one, or the game usually won't start.",
                    "Doppelt installiert: ${d.files.joinToString(" und ") { it.substringAfterLast('/') }} (beide enthalten „${d.modId}“). Entferne eine, sonst startet das Spiel meist nicht."),
                    color = MaterialTheme.colorScheme.error)
            }
            if (all.isEmpty()) CenteredMessage(tr("Everything matches", "Alles stimmt überein"),
                trn(report.files.size, "The pack's 1 file is there, nothing extra.", "All ${report.files.size} files of the pack are there, nothing extra.",
                    "Die 1 Datei des Packs ist da, nichts Zusätzliches.", "Alle ${report.files.size} Dateien des Packs sind da, nichts Zusätzliches."), icon = Icons.CircleCheck)
            else LazyColumn(
                Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(extra.card),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                group(Group.MISSING, tr("Not installed yet", "Noch nicht installiert"), "", groups, colors, selected, focused, adopted, vm)
                group(Group.CHANGED, tr("Different version", "Andere Version"), "", groups, colors, selected, focused, adopted, vm)
                group(Group.UNTRACKED, tr("Not in the pack", "Nicht im Pack"), tr("installed in the launcher only", "nur im Launcher installiert"), groups, colors, selected, focused, adopted, vm)
                group(Group.DISABLED, tr("Turned off", "Ausgeschaltet"), tr("in the launcher", "im Launcher"), groups, colors, selected, focused, adopted, vm)
            }
        }
        // nothing to select: no panel for acting on a selection
        if (all.isNotEmpty()) SidePanel(vm, instance, groups, onFix, onReview, Modifier.width(340.dp).fillMaxHeight())
    }
}

@Composable
private fun Summary(instance: GameInstance, r: InstanceCheckReport, onReveal: (java.nio.file.Path) -> Unit, packLoader: dev.visualpakku.core.model.Loader? = null) {
    val extra = AppTheme.extra
    val bad = r.problems.size
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                listOfNotNull(
                    if (bad == 0) tr("${r.ok} of ${r.files.size} pack files are there", "${r.ok} von ${r.files.size} Pack-Dateien sind da")
                    else tr("$bad of ${r.files.size} pack files differ", "$bad von ${r.files.size} Pack-Dateien weichen ab"),
                    r.extra.takeIf { it.isNotEmpty() }?.let { trn(it.size, "1 file not in the pack", "${it.size} files not in the pack", "1 Datei nicht im Pack", "${it.size} Dateien nicht im Pack") },
                ).joinToString(" · "),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            )
            // files aren't everything: the pack's status also counts the loader version
            packLoader?.takeIf { l ->
                l.version.isNotBlank() && instance.loader.equals(l.name, ignoreCase = true) && instance.loaderVersion != l.version
            }?.let { l ->
                val newer = instance.loaderVersion != null && dev.visualpakku.core.compat.VersionRanges.compare(instance.loaderVersion!!, l.version) > 0
                Text(
                    if (newer) tr("Loader: ${l.displayName} ${instance.loaderVersion} here, newer than the pack's ${l.version}",
                        "Loader: hier ${l.displayName} ${instance.loaderVersion}, neuer als ${l.version} im Pack")
                    else tr("Loader: ${l.displayName} ${instance.loaderVersion ?: "?"} here, the pack has ${l.version}",
                        "Loader: hier ${l.displayName} ${instance.loaderVersion ?: "?"}, das Pack hat ${l.version}"),
                    style = MaterialTheme.typography.bodySmall, color = extra.warning,
                )
            }
            Text(instance.gameDir.toString(), style = MaterialTheme.typography.labelSmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconAction(Icons.FolderOpen, tr("Open the mods folder", "Mods-Ordner öffnen")) {
            onReveal(instance.gameDir.resolve("mods").takeIf { java.nio.file.Files.isDirectory(it) } ?: instance.gameDir)
        }
    }
}

private fun LazyListScope.group(
    g: Group, title: String, subtitle: String, groups: Map<Group, List<Row>>, colors: Map<Group, Color>,
    selected: Set<String>, focused: String?, adopted: Map<String, AdoptState>, vm: InstanceCheckViewModel,
) {
    val list = groups[g].orEmpty()
    if (list.isEmpty()) return
    val color = colors.getValue(g)
    item(key = "h:$g") {
        val keys = list.map { it.key }
        val all = keys.all { it in selected }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(all, { vm.setSelected(keys, it) })
            Box(Modifier.size(8.dp).clip(MaterialTheme.shapes.extraSmall).background(color))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("${list.size}", style = MaterialTheme.typography.labelMedium, color = AppTheme.extra.subtle)
            Spacer(Modifier.width(10.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    items(list, key = { "${g}:${it.key}" }) { row -> FileRow(row, color, row.key in selected, row.key == focused, adopted[row.key], vm) }
}

@Composable
private fun FileRow(row: Row, color: Color, checked: Boolean, focused: Boolean, adopted: AdoptState?, vm: InstanceCheckViewModel) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth()
            .background(if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .clickable { vm.focus(row.key) }.padding(start = 6.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked, { vm.toggle(row.key) })
        Text(when (row.group) { Group.MISSING -> "−"; Group.CHANGED -> "~"; Group.UNTRACKED -> "?"; Group.DISABLED -> "○" },
            color = color, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(row.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.file, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        row.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp)) }
        if (row.needsBrowser) Pill(tr("download in browser", "im Browser laden"), extra.curseForge)
        when (adopted) {
            is AdoptState.Added -> Pill(tr("in your changes", "in deinen Änderungen"), MaterialTheme.colorScheme.primary)
            AdoptState.Working -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            else -> Unit
        }
    }
}

@Composable
private fun SidePanel(
    vm: InstanceCheckViewModel, instance: GameInstance, groups: Map<Group, List<Row>>,
    onFix: (GameInstance) -> Unit, onReview: () -> Unit, modifier: Modifier,
) {
    val extra = AppTheme.extra
    val selected by vm.selected.collectAsState()
    val focused by vm.focused.collectAsState()
    val identified by vm.identified.collectAsState()
    val adopted by vm.adopted.collectAsState()
    val removal by vm.lastRemoval.collectAsState()
    val busy by vm.busy.collectAsState()
    fun sel(g: Group) = groups[g].orEmpty().map { it.key }.filter { it in selected }
    val untracked = sel(Group.UNTRACKED)
    val untrackedActive = untracked.filterNot { it.endsWith(".disabled") || adopted[it] is AdoptState.Added }
    val disabled = sel(Group.DISABLED)
    val toInstall = sel(Group.MISSING) + sel(Group.CHANGED)
    val taken = adopted.values.count { it is AdoptState.Added }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // what to do with the selection
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (selected.isEmpty()) tr("Select files", "Dateien auswählen") else trn(selected.size, "1 selected", "${selected.size} selected", "1 ausgewählt", "${selected.size} ausgewählt"),
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (selected.isNotEmpty()) TextButton(onClick = vm::clearSelection) { Text(tr("Clear", "Leeren")) }
            }
            if (selected.isEmpty()) Text(tr("Tick files on the left, or a whole group, to act on them.", "Hake links Dateien oder ganze Gruppen an, um etwas mit ihnen zu tun."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            if (toInstall.isNotEmpty()) BlockButton(onClick = { onFix(instance) }, modifier = Modifier.fillMaxWidth()) {
                IconLabel(Icons.Download, tr("Install from the pack", "Aus dem Pack installieren"))
            }
            if (untrackedActive.isNotEmpty() && vm.canAdopt) BlockButton(onClick = { untrackedActive.forEach(vm::adopt) }, modifier = Modifier.fillMaxWidth()) {
                IconLabel(Icons.Plus, tr("Add to pack", "Ins Pack übernehmen"))
            }
            if (untracked.isNotEmpty()) BlockButton(variant = BlockVariant.Danger, enabled = !busy, onClick = { vm.removeFromInstance(untracked) }, modifier = Modifier.fillMaxWidth()) {
                IconLabel(Icons.Trash2, tr("Remove from instance", "Aus der Instanz entfernen"))
            }
            if (disabled.isNotEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = { vm.enable(disabled) }, modifier = Modifier.fillMaxWidth()) {
                IconLabel(Icons.Check, tr("Turn on", "Einschalten"))
            }
            if (untracked.isNotEmpty()) Text(tr("Removed files go to a backup. You can undo.",
                "Entfernte Dateien landen im Backup. Rückgängig möglich."),
                style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }

        removal?.let { r ->
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(trn(r.relPaths.size, "1 file removed", "${r.relPaths.size} files removed", "1 Datei entfernt", "${r.relPaths.size} Dateien entfernt"),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::undoRemoval) { IconLabel(Icons.Undo2, tr("Undo", "Rückgängig")) }
            }
        }

        if (taken > 0) BlockButton(variant = BlockVariant.Secondary, onClick = onReview, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.ShoppingBasket, trn(taken, "Review 1 change", "Review $taken changes", "1 Änderung prüfen", "$taken Änderungen prüfen"))
        }

        // the file you clicked
        focused?.let { key ->
            val row = groups.values.flatten().firstOrNull { it.key == key } ?: return@let
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(row.title, fontWeight = FontWeight.SemiBold)
                Text(key, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = extra.subtle)
                Text(when (row.group) {
                    Group.MISSING -> tr("The pack has this file, the instance doesn't.", "Das Pack hat diese Datei, die Instanz nicht.")
                    Group.CHANGED -> row.hint ?: ""
                    Group.UNTRACKED -> tr("Installed in the launcher, not part of the pack. Players installing the pack don't get it; a server that has it refuses them.",
                        "Im Launcher installiert, nicht Teil des Packs. Wer das Pack installiert, bekommt sie nicht; ein Server, der sie hat, lässt diese Spieler nicht rein.")
                    Group.DISABLED -> tr("Part of the pack, but switched off in the launcher.", "Teil des Packs, aber im Launcher ausgeschaltet.")
                }, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (row.group == Group.UNTRACKED) {
                    when {
                        key !in identified -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                            Text(tr("Looking it up on Modrinth …", "Suche auf Modrinth …"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                        identified[key]?.modrinth != null -> identified[key]!!.modrinth!!.let { hit ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ProjectIcon(hit.iconUrl, hit.name, 28.dp, 6.dp)
                                Column {
                                    Text(hit.name, fontWeight = FontWeight.Medium)
                                    Text(tr("on Modrinth: added as a project", "auf Modrinth: wird als Projekt hinzugefügt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        else -> Text(tr("Not on Modrinth: would be added as a local file.", "Nicht auf Modrinth: käme als lokale Datei hinzu."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                }
            }
        }
    }
}

/**
 * Checking an instance: the launcher's logo, big and pixel-sharp, with a magnifying glass going
 * over it in a slow figure of eight, like someone looking closely at every file.
 */
@Composable
private fun CheckingAnimation(instance: GameInstance, text: String) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition()
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(2400, easing = androidx.compose.animation.core.LinearEasing)))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                // the launcher, in a slot
                Box(Modifier.size(128.dp).slot(), contentAlignment = Alignment.Center) {
                    PixelIcons.of(instance.launcher)?.let { PixelIcon(it, 96.dp, color = launcherColor(instance.launcher)) }
                        ?: AppIcon(Icons.FolderOpen, AppTheme.extra.muted, 64.dp)
                }
                // the magnifier: a figure of eight over the logo (snapped to 2dp, so it moves in pixel steps)
                val x = (kotlin.math.sin(phase) * 34f / 2f).toInt() * 2
                val y = (kotlin.math.sin(phase * 2) * 16f / 2f).toInt() * 2
                Box(Modifier.offset(x = x.dp + 18.dp, y = y.dp + 12.dp).size(80.dp), contentAlignment = Alignment.Center) {
                    // the lens shows the logo a bit lighter, like it's magnified; a hard pixel shadow under the glass
                    Box(Modifier.size(40.dp).offset(x = (-8).dp, y = (-8).dp).background(Color.White.copy(alpha = 0.12f)))
                    Box(Modifier.offset(x = 4.dp, y = 4.dp)) { AppIcon(Icons.Search, Color.Black.copy(alpha = 0.7f), 80.dp) }
                    AppIcon(Icons.Search, Color(0xFFE8E6E1), 80.dp)
                }
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
        }
    }
}
