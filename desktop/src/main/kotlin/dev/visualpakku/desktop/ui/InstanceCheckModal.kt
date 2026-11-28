package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.sync.CheckState
import dev.visualpakku.core.sync.CheckedFile
import dev.visualpakku.core.sync.InstanceCheckReport
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.CheckStep
import dev.visualpakku.desktop.state.InstanceCheckViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel

/**
 * "Check an instance": which mods, resource packs and shaders an instance should have according to
 * the pack, and which it really has. For packs someone exported somewhere and now "10 mods are missing".
 */
@Composable
fun InstanceCheckModal(
    vm: InstanceCheckViewModel, window: java.awt.Frame?,
    onFix: (GameInstance) -> Unit, onReveal: (java.nio.file.Path) -> Unit, onClose: () -> Unit,
    /** Open the changes (after files were taken into the pack). */
    onReview: () -> Unit = {},
) {
    val step by vm.step.collectAsState()
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.width(760.dp).heightIn(max = 760.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (step is CheckStep.Done || step is CheckStep.Failed) IconAction(Icons.ArrowLeft, tr("Other instance", "Andere Instanz"), onClick = vm::back)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(tr("Check an instance", "Instanz prüfen"), fontFamily = Pixel, fontSize = 20.sp)
                    Text(tr("Which files ${vm.pack.name} needs there, and which are really there", "Welche Dateien ${vm.pack.name} dort braucht, und welche wirklich da sind"),
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                }
                IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
            }
            when (val s = step) {
                is CheckStep.Choose -> Chooser(vm, s.instances, window)
                is CheckStep.Checking -> Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(tr("Checking every file in ${s.instance.name} …", "Prüfe jede Datei in ${s.instance.name} …"), color = AppTheme.extra.muted)
                }
                is CheckStep.Done -> Report(vm, s.instance, s.report, onFix, onReveal, onReview)
                is CheckStep.Failed -> WarningText(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(22.dp))
            }
        }
    }
}

@Composable
private fun Chooser(vm: InstanceCheckViewModel, instances: List<GameInstance>?, window: java.awt.Frame?) {
    val extra = AppTheme.extra
    Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (instances == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(tr("Looking for instances …", "Suche Instanzen …"), color = extra.muted)
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(instances, key = { it.root.toString() }) { inst ->
                    Row(
                        Modifier.fillMaxWidth().hoverScale(1.006f).clip(MaterialTheme.shapes.medium).background(extra.card)
                            .clickable { vm.check(inst) }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LocalImageIcon(inst.iconPath, inst.name, 32.dp, 8.dp)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(inst.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (vm.isLinked(inst)) Pill(tr("linked", "verknüpft"), MaterialTheme.colorScheme.primary)
                            }
                            Text(listOfNotNull(inst.mcVersion?.let { "Minecraft $it" }, inst.loader?.let { dev.visualpakku.core.model.Loader(it, "").displayName }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                        LauncherChip(inst.launcher)
                        AppIcon(Icons.ChevronRight, extra.muted)
                    }
                }
            }
            TextButton(onClick = { FolderPicker.pick(tr("Instance or .minecraft folder", "Instanz- oder .minecraft-Ordner"), window)?.let(vm::checkFolder) }) {
                IconLabel(Icons.FolderOpen, tr("Another folder (e.g. a friend's instance) …", "Anderer Ordner (z. B. die Instanz eines Freundes) …"))
            }
        }
    }
}

@Composable
internal fun Report(vm: InstanceCheckViewModel, instance: GameInstance, r: InstanceCheckReport, onFix: (GameInstance) -> Unit, onReveal: (java.nio.file.Path) -> Unit,
                    onReview: () -> Unit = {}) {
    val adopted by vm.adopted.collectAsState()
    val extra = AppTheme.extra
    val missing = r.of(CheckState.MISSING) + r.of(CheckState.OTHER_VERSION) + r.of(CheckState.DIFFERENT)
    val allGood = r.problems.isEmpty()
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // summary
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Ring(r.ok, r.files.size, if (allGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (allGood) tr("Everything is there", "Alles ist da")
                    else trn(missing.size, "1 file is missing or wrong", "${missing.size} files are missing or wrong", "1 Datei fehlt oder ist falsch", "${missing.size} Dateien fehlen oder sind falsch")
                        .let { t -> if (r.of(CheckState.DISABLED).isNotEmpty()) t + tr(", ${r.of(CheckState.DISABLED).size} disabled", ", ${r.of(CheckState.DISABLED).size} deaktiviert") else t },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                Text("${instance.name} · ${instance.launcher.displayName}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Text(instance.gameDir.toString(), style = MaterialTheme.typography.labelSmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // details
        val errorColor = MaterialTheme.colorScheme.error
        val primary = MaterialTheme.colorScheme.primary
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            section(CheckState.MISSING, r, tr("Missing", "Fehlt"), errorColor)
            section(CheckState.OTHER_VERSION, r, tr("Other version installed", "Andere Version installiert"), extra.warning)
            section(CheckState.DIFFERENT, r, tr("Different file content", "Anderer Dateiinhalt"), extra.warning)
            section(CheckState.DISABLED, r, tr("Disabled in the launcher", "Im Launcher deaktiviert"), extra.muted)
            if (r.extra.isNotEmpty()) {
                val active = r.extra.filterNot { it.endsWith(".disabled") }
                item(key = "extra-h") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionHeader(tr("In the instance, not in the pack", "In der Instanz, nicht im Pack"), r.extra.size, extra.warning) }
                        val open = active.filter { adopted[it] == null }
                        if (vm.canAdopt && open.size > 1) TextButton(onClick = vm::adoptAll) {
                            IconLabel(Icons.Plus, tr("Add all ${open.size} to the pack", "Alle ${open.size} zum Pack hinzufügen"))
                        }
                    }
                }
                if (active.isNotEmpty()) item(key = "extra-hint") {
                    Text(tr("Players who install the pack won't get these. If the server has them, they can't join.",
                        "Wer das Pack installiert, bekommt diese nicht. Hat der Server sie, kann man nicht joinen."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
                }
                items(r.extra, key = { "extra:$it" }) { p -> ExtraLine(vm, p, adopted[p]) }
            }
            if (allGood && r.extra.isEmpty()) item(key = "ok") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(6.dp)) {
                    AppIcon(Icons.CircleCheck, primary, 16.dp)
                    Text(trn(r.files.size, "The 1 file of the pack is there.", "All ${r.files.size} files of the pack are there.", "Die 1 Datei des Packs ist da.", "Alle ${r.files.size} Dateien des Packs sind da."), color = extra.muted)
                }
            }
        }
        // actions
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            IconAction(if (copied) Icons.Check else Icons.ListChecks, if (copied) tr("Copied", "Kopiert") else tr("Copy the report as text (to send it)", "Bericht als Text kopieren (zum Verschicken)")) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(r.asText(vm.pack.name))); copied = true
            }
            IconAction(Icons.FolderOpen, tr("Open the mods folder", "Mods-Ordner öffnen")) {
                onReveal(instance.gameDir.resolve("mods").takeIf { java.nio.file.Files.isDirectory(it) } ?: instance.gameDir)
            }
            Spacer(Modifier.weight(1f))
            val taken = adopted.values.count { it is dev.visualpakku.desktop.state.AdoptState.Added }
            if (taken > 0) BlockButton(variant = if (missing.isEmpty()) BlockVariant.Primary else BlockVariant.Secondary, onClick = onReview) {
                IconLabel(Icons.ShoppingBasket, trn(taken, "Review 1 change", "Review $taken changes", "1 Änderung prüfen", "$taken Änderungen prüfen"))
            }
            if (missing.isNotEmpty()) BlockButton(onClick = { onFix(instance) }) {
                IconLabel(Icons.Download, tr("Install missing (${missing.size})", "Fehlende installieren (${missing.size})"))
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(state: CheckState, r: InstanceCheckReport, title: String, color: Color) {
    val list = r.of(state)
    if (list.isEmpty()) return
    item(key = "h:$state") { SectionHeader(title, list.size, color) }
    items(list, key = { "${state}:${it.relPath}" }) { f -> CheckLine(f, color) }
}

@Composable
private fun SectionHeader(title: String, count: Int, color: Color) {
    Row(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).clip(MaterialTheme.shapes.extraSmall).background(color))
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
        Text("$count", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun CheckLine(f: CheckedFile, color: Color) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(f.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.relPath.substringAfterLast('/'), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = extra.subtle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        f.otherFile?.let { Text(tr("has $it", "hat $it"), style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp)) }
        if (f.needsBrowser) Pill(tr("download in browser", "im Browser laden"), extra.curseForge)
        if (f.state == CheckState.DISABLED) Text(tr("enable it in the launcher", "im Launcher aktivieren"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
    }
}

/** A file only the instance has: "Add to pack", then what it was added as. */
@Composable
private fun ExtraLine(vm: InstanceCheckViewModel, relPath: String, state: dev.visualpakku.desktop.state.AdoptState?) {
    val extra = AppTheme.extra
    val disabled = relPath.endsWith(".disabled")
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(relPath.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
            color = if (disabled) extra.subtle else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        when {
            disabled -> Text(tr("disabled", "deaktiviert"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp))
            state is dev.visualpakku.desktop.state.AdoptState.Working -> CircularProgressIndicator(Modifier.size(14.dp).padding(end = 6.dp), strokeWidth = 2.dp)
            state is dev.visualpakku.desktop.state.AdoptState.Added -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp)) {
                AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                Text(if (state.asModrinth) tr("${state.name} (Modrinth) in your changes", "${state.name} (Modrinth) in deinen Änderungen")
                    else tr("in your changes as a local file", "als lokale Datei in deinen Änderungen"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
            state is dev.visualpakku.desktop.state.AdoptState.Failed -> WarningText(state.message, color = MaterialTheme.colorScheme.error)
            vm.canAdopt -> TextButton(onClick = { vm.adopt(relPath) }) { IconLabel(Icons.Plus, tr("Add to pack", "Zum Pack hinzufügen")) }
        }
    }
}

@Composable
private fun FileLine(name: String, hint: String?, color: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle) }
    }
}

/** "286 / 296" in a ring that fills up. */
@Composable
private fun Ring(ok: Int, total: Int, color: Color) {
    val frac by animateFloatAsState(if (total == 0) 1f else ok / total.toFloat(), tween(700))
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 6.dp.toPx()
            val s = Size(size.width - w, size.height - w)
            val o = Offset(w / 2, w / 2)
            drawArc(track, 0f, 360f, false, o, s, style = Stroke(w))
            drawArc(color, -90f, 360f * frac, false, o, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$ok", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("/ $total", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
        }
    }
}
