package dev.visualpakku.desktop.ui

import androidx.compose.foundation.border
import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.SyncChange
import dev.visualpakku.core.sync.SyncPlan
import dev.visualpakku.desktop.state.SyncStep
import dev.visualpakku.desktop.state.SyncViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path

@Composable
fun SyncScreen(vm: SyncViewModel, window: Frame?, onClose: () -> Unit, onReveal: (Path) -> Unit, onOpenUrl: (String) -> Unit = {}) {
    val step by vm.step.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackLink(vm.pack.name, onClose)
            Spacer(Modifier.width(8.dp))
            Text(tr("Update instance", "Instanz aktualisieren"), style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(16.dp))

        when (val s = step) {
            SyncStep.Discovering -> Loading(tr("Looking for instances …", "Suche Instanzen …"))
            is SyncStep.ChooseInstance -> InstancePicker(vm, s.instances, window)
            is SyncStep.Planning -> Loading(tr("Comparing with ${s.instance.name} …", "Vergleiche mit ${s.instance.name} …"))
            is SyncStep.Creating -> Loading(s.label)
            is SyncStep.HandedOver -> CenteredMessage(
                if (s.opened) tr("Opened in ${s.launcher.displayName}", "In ${s.launcher.displayName} geöffnet") else tr("Ready for ${s.launcher.displayName}", "Bereit für ${s.launcher.displayName}"),
                if (s.opened) tr("${s.launcher.displayName} imports ${s.file.fileName} as a new profile. Confirm it there.", "${s.launcher.displayName} importiert ${s.file.fileName} als neues Profil. Bestätige es dort.")
                else tr("Import ${s.file.fileName} in ${s.launcher.displayName}: Create Custom Profile → Import.", "${s.file.fileName} in ${s.launcher.displayName} importieren: Eigenes Profil erstellen → Importieren."),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(s.file.parent) }) { Text(tr("Show file", "Datei zeigen")) }
                    BlockButton(onClick = onClose) { Text(tr("Done", "Fertig")) }
                }
            }
            is SyncStep.Review -> Review(vm, s.instance, s.plan, s.overwrite, onOpenUrl)
            is SyncStep.Applying -> Applying(s)
            is SyncStep.Done -> {
                val r = s.result
                CenteredMessage(
                    if (r.errors.isEmpty()) tr("${s.instance.name} is up to date", "${s.instance.name} ist aktuell") else tr("Finished with errors", "Mit Fehlern abgeschlossen"),
                    buildString {
                        append(tr("${r.written} installed, ${r.removed} removed", "${r.written} installiert, ${r.removed} entfernt"))
                        if (r.skipped > 0) append(tr(", ${r.skipped} skipped", ", ${r.skipped} übersprungen"))
                        append(".")
                        r.errors.forEach { append("\n• $it") }
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.backupDir?.let { dir -> BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(dir) }) { Text(tr("Open backup", "Backup öffnen")) } }
                        BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(s.instance.gameDir) }) { Text(tr("Open instance", "Instanz öffnen")) }
                        LocalLaunchers.current?.takeIf { s.instance.launcher != dev.visualpakku.core.instances.LauncherKind.FOLDER }?.let { control ->
                            // Prism starts the instance itself; the others open the app (no way to start an instance from outside).
                            val canPlay = control.info(s.instance.launcher).canLaunchInstance
                            BlockButton(variant = BlockVariant.Secondary, onClick = { control.launch(s.instance) }) {
                                IconLabel(if (canPlay) Icons.ChevronRight else Icons.ExternalLink,
                                    if (canPlay) tr("Play", "Spielen") else tr("Open ${s.instance.launcher.displayName}", "${s.instance.launcher.displayName} öffnen"))
                            }
                        }
                        BlockButton(onClick = onClose) { Text(tr("Done", "Fertig")) }
                    }
                }
            }
            is SyncStep.Failed -> CenteredMessage(tr("Updating the instance failed", "Instanz aktualisieren fehlgeschlagen"), s.message) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = vm::chooseOther) { Text(tr("Other instance", "Andere Instanz")) }
                    if (s.instance != null) BlockButton(onClick = vm::replan) { Text(tr("Try again", "Erneut versuchen")) }
                }
            }
        }
    }
}

@Composable
private fun Loading(text: String) = LoadingState(text)

@Composable
private fun InstancePicker(vm: SyncViewModel, instances: List<GameInstance>, window: Frame?) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NewInLauncher(vm)
        InstanceList(
        instances = instances,
        hint = "",
        expectedMc = vm.pack.mcVersions.firstOrNull(),
        expectedLoader = vm.pack.loaders.firstOrNull()?.name,
        window = window,
        onPickFolder = vm::pickFolder,
        onSelect = vm::select,
    )
    }
}

/** "Create new in: Prism · Modrinth App · GDLauncher · CurseForge" (installed ones only). */
@Composable
private fun NewInLauncher(vm: SyncViewModel) {
    val control = vm.launchers ?: return
    val extra = AppTheme.extra
    val kinds = listOf(LauncherKind.PRISM, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER, LauncherKind.CURSEFORGE)
    val installed = remember { kinds.filter { control.executable(it) != null } }
    if (installed.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("NEW IN A LAUNCHER", "NEU IN EINEM LAUNCHER"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            installed.forEach { kind ->
                val (body, action) = when (kind) {
                    LauncherKind.PRISM -> tr("Creates a new instance and installs the pack into it.", "Legt eine neue Instanz an und installiert das Pack hinein.") to vm::newPrismInstance
                    LauncherKind.CURSEFORGE -> tr("Exports a CurseForge zip; import it in the app (Create Custom Profile → Import).", "Exportiert eine CurseForge-Zip; in der App importieren (Eigenes Profil → Importieren).") to { vm.newProfileIn(kind) }
                    else -> tr("Opens the pack as a new profile in the app (.mrpack).", "Öffnet das Pack als neues Profil in der App (.mrpack).") to { vm.newProfileIn(kind) }
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(extra.card).clickable(onClick = action).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIcon(Icons.Plus, launcherColor(kind), 16.dp)
                        Text(kind.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        LauncherStatePill(rememberLauncherState(kind))
                    }
                    Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
        Text(tr("OR INTO AN EXISTING INSTANCE", "ODER IN EINE BESTEHENDE INSTANZ"), style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Review(vm: SyncViewModel, instance: GameInstance, plan: SyncPlan, overwrite: Set<String>, onOpenUrl: (String) -> Unit) {
    val extra = AppTheme.extra
    val visible = plan.changes.filter { it.kind != ChangeKind.UNCHANGED }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(instance.name, style = MaterialTheme.typography.titleMedium)
                    LauncherStatePill(rememberLauncherState(instance.launcher))
                }
                WithTooltip(instance.gameDir.toString()) {
                    Text(instance.launcher.displayName, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
            }
            TextButton(onClick = vm::chooseOther) { Text(tr("Other instance", "Andere Instanz")) }
        }
        Spacer(Modifier.height(10.dp))
        // one line, only what's actually going to happen
        Text(
            listOfNotNull(
                plan.loader?.let { l -> "${l.displayName} ${l.from ?: "?"} → ${l.to}" },
                plan.count(ChangeKind.NEW).takeIf { it > 0 }?.let { tr("$it to install", "$it zu installieren") },
                plan.count(ChangeKind.UPDATED).takeIf { it > 0 }?.let { tr("$it to replace", "$it zu ersetzen") },
                plan.count(ChangeKind.REMOVED).takeIf { it > 0 }?.let { tr("$it to remove", "$it zu entfernen") },
                plan.count(ChangeKind.CONFLICT).takeIf { it > 0 }?.let { trn(it, "1 changed in the instance", "$it changed in the instance", "1 in der Instanz geändert", "$it in der Instanz geändert") },
                plan.count(ChangeKind.MANUAL).takeIf { it > 0 }?.let { tr("$it to download by hand", "$it manuell zu laden") },
            ).ifEmpty { listOf(tr("Nothing to do", "Nichts zu tun")) }.joinToString("  ·  "),
            style = MaterialTheme.typography.bodyMedium,
        )
        plan.blockedReason?.let { reason ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WarningText(reason, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = vm::replan) { Text(tr("Compare again", "Erneut vergleichen")) }
            }
        }
        // live: disappears as soon as the launcher is closed
        plan.closeFirst?.let { kind ->
            val state = rememberLauncherState(kind)
            if (state == null || state == dev.visualpakku.core.launchers.LauncherState.RUNNING)
                WarningText(tr("${kind.displayName} is open. Close it first: the app manages its own files and only notices new files on its next start.",
                    "${kind.displayName} ist geöffnet. Bitte vorher schließen: Die App verwaltet ihre Dateien selbst und erkennt neue Dateien erst beim nächsten Start."),
                    modifier = Modifier.padding(top = 6.dp))
        }
        plan.loader?.let { LoaderRow(it, instance) }
        plan.warnings.forEach { WarningText(it, modifier = Modifier.padding(top = 6.dp)) }
        vm.blockedFiles(plan).takeIf { it.isNotEmpty() }?.let { BlockedDownloads(it, onOpenUrl) }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.weight(1f)) {
            if (visible.isEmpty() && plan.loader != null) CenteredMessage(tr("Only the loader version", "Nur die Loader-Version"),
                tr("The files already match the pack.", "Die Dateien entsprechen bereits dem Pack."))
            else if (visible.isEmpty()) CenteredMessage(tr("All up to date", "Alles aktuell"), tr("The instance already matches the pack.", "Die Instanz entspricht bereits dem Pack."))
            else LazyColumn(Modifier.clip(MaterialTheme.shapes.large).background(extra.card), contentPadding = PaddingValues(vertical = 4.dp)) {
                // grouped under what happens to them, instead of a badge on every row
                visible.groupBy { it.kind }.toSortedMap(compareBy { it.ordinal }).forEach { (kind, list) ->
                    item(key = "h:$kind") {
                        Text(
                            when (kind) {
                                ChangeKind.NEW -> tr("To install", "Zu installieren")
                                ChangeKind.UPDATED -> tr("To replace", "Zu ersetzen")
                                ChangeKind.REMOVED -> tr("To remove", "Zu entfernen")
                                ChangeKind.CONFLICT -> tr("Changed in the instance", "In der Instanz geändert")
                                ChangeKind.MANUAL -> tr("Download by hand", "Manuell laden")
                                ChangeKind.UNCHANGED -> ""
                            } + "  ${list.size}",
                            style = MaterialTheme.typography.labelLarge, color = extra.muted, modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp),
                        )
                    }
                    items(list, key = { it.kind.name + it.relPath }) { ChangeRow(it, it.relPath in overwrite) { vm.toggleOverwrite(it.relPath) } }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Replaced files go to a backup.", "Ersetzte Dateien landen im Backup."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.weight(1f),
            )
            BlockButton(onClick = vm::apply, enabled = plan.blockedReason == null && (plan.actionable.any { it.kind != ChangeKind.CONFLICT } || plan.loader?.canSet == true || overwrite.isNotEmpty())) {
                IconLabel(Icons.RefreshCw, tr("Update instance", "Instanz aktualisieren"))
            }
        }
    }
}

/** The loader version the instance gets, or how to set it in launchers we can't write to. */
@Composable
private fun LoaderRow(l: dev.visualpakku.core.sync.LoaderSync, instance: GameInstance) {
    val extra = AppTheme.extra
    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(if (l.downgrade) Icons.TriangleAlert else Icons.ArrowUp, if (l.downgrade) extra.warning else MaterialTheme.colorScheme.secondary, 16.dp)
        Column(Modifier.weight(1f)) {
            Text(tr("${l.displayName} ${l.from ?: "?"} → ${l.to}", "${l.displayName} ${l.from ?: "?"} → ${l.to}"), fontWeight = FontWeight.Medium)
            Text(when {
                !l.canSet -> tr("Set it to ${l.to} in ${instance.launcher.displayName} (the instance's settings): Visual Pakku can't change it there.",
                    "Stell sie in ${instance.launcher.displayName} auf ${l.to} (Einstellungen der Instanz): Dort kann Visual Pakku sie nicht ändern.")
                l.downgrade -> tr("The instance has a newer version than the pack. Updating sets it back to ${l.to}. To keep ${l.from}, set it in the pack's settings instead.",
                    "Die Instanz hat eine neuere Version als das Pack. Beim Aktualisieren wird sie auf ${l.to} zurückgesetzt. Um ${l.from} zu behalten, stell sie stattdessen in den Pack-Einstellungen ein.")
                else -> tr("${instance.launcher.displayName} installs it on the next start.", "${instance.launcher.displayName} installiert sie beim nächsten Start.")
            }, style = MaterialTheme.typography.bodySmall, color = if (l.downgrade) extra.warning else extra.muted)
        }
    }
}

@Composable
private fun ChangeRow(change: SyncChange, overwrite: Boolean, onToggle: () -> Unit) {
    val extra = AppTheme.extra
    val (label, color) = when (change.kind) {
        ChangeKind.NEW -> tr("New", "Neu") to MaterialTheme.colorScheme.secondary
        ChangeKind.UPDATED -> tr("Updated", "Aktualisiert") to MaterialTheme.colorScheme.primary
        ChangeKind.REMOVED -> tr("Removed", "Entfernt") to MaterialTheme.colorScheme.error
        ChangeKind.CONFLICT -> tr("Conflict", "Konflikt") to extra.warning
        ChangeKind.MANUAL -> tr("Manual", "Manuell") to extra.warning
        ChangeKind.UNCHANGED -> "" to Color.Unspecified
    }
    @Suppress("UNUSED_VARIABLE") val unused = label to color
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(change.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = when {
                change.kind == ChangeKind.UPDATED && change.oldRelPath != null && change.oldRelPath != change.relPath ->
                    "${change.oldRelPath.orEmpty().substringAfterLast('/')} → ${change.relPath.substringAfterLast('/')}"
                change.kind == ChangeKind.CONFLICT -> tr("Changed in the instance. Only overwritten if selected.", "In der Instanz geändert. Wird nur überschrieben, wenn ausgewählt.")
                change.kind == ChangeKind.MANUAL -> tr("Download in the browser (see above)", "Im Browser herunterladen (siehe oben)")
                else -> change.relPath.substringAfterLast('/')
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        change.desired?.origin?.takeIf { it == dev.visualpakku.core.model.Origin.LOCAL_FILE }?.let {
            Text(tr("local file", "lokale Datei"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (change.kind == ChangeKind.CONFLICT) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(overwrite, { onToggle() }, Modifier.size(28.dp))
                Text(tr("Overwrite", "Überschreiben"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

@Composable
private fun Applying(s: SyncStep.Applying) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Writing to ${s.instance.name} …", "Schreibe in ${s.instance.name} …"), style = MaterialTheme.typography.titleMedium)
        if (s.total > 0) {
            LinearProgressIndicator(progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) }, modifier = Modifier.width(420.dp))
            Text("%.1f / %.1f MB".format(s.done / 1e6, s.total / 1e6), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        } else {
            LinearProgressIndicator(Modifier.width(420.dp))
        }
    }
}

/** Prism-style: files the author only allows to download on curseforge.com. */
@Composable
private fun BlockedDownloads(files: List<dev.visualpakku.core.curseforge.BlockedFile>, onOpenUrl: (String) -> Unit) {
    val extra = AppTheme.extra
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(MaterialTheme.shapes.medium)
            .background(extra.warning.copy(alpha = 0.08f)).border(1.dp, extra.warning.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Download, extra.warning, 18.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    trn(files.size, "1 file has to be downloaded in the browser", "${files.size} files have to be downloaded in the browser",
                        "1 Datei muss im Browser heruntergeladen werden", "${files.size} Dateien müssen im Browser heruntergeladen werden"),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    tr("Their authors don't allow downloads through other apps. Click download on each page; Visual Pakku picks the files up from your Downloads folder automatically.",
                        "Die Autoren erlauben keine Downloads über andere Apps. Klicke auf jeder Seite auf Download; Visual Pakku holt die Dateien automatisch aus deinem Downloads-Ordner."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted,
                )
            }
            BlockButton(onClick = { files.forEach { onOpenUrl(it.pageUrl) } }) { IconLabel(Icons.ExternalLink, tr("Open all", "Alle öffnen")) }
        }
        files.forEach { f ->
            Row(Modifier.padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.projectName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.fileName, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { onOpenUrl(f.pageUrl) }) { IconLabel(Icons.ExternalLink, tr("Open", "Öffnen")) }
            }
        }
        Row(Modifier.padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Text(tr("Watching your Downloads folder …", "Beobachte deinen Downloads-Ordner …"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }
}
