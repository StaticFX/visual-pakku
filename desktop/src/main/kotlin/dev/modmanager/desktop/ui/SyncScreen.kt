package dev.modmanager.desktop.ui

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
import dev.modmanager.core.instances.GameInstance
import dev.modmanager.core.instances.LauncherKind
import dev.modmanager.core.sync.ChangeKind
import dev.modmanager.core.sync.SyncChange
import dev.modmanager.core.sync.SyncPlan
import dev.modmanager.desktop.state.SyncStep
import dev.modmanager.desktop.state.SyncViewModel
import dev.modmanager.desktop.theme.AppTheme
import java.awt.Frame
import java.nio.file.Path

@Composable
fun SyncScreen(vm: SyncViewModel, window: Frame?, onClose: () -> Unit, onReveal: (Path) -> Unit) {
    val step by vm.step.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("← ${vm.pack.name}") }
            Spacer(Modifier.width(8.dp))
            Text("Mit Launcher synchronisieren", style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(16.dp))

        when (val s = step) {
            SyncStep.Discovering -> Loading("Suche Instanzen …")
            is SyncStep.ChooseInstance -> InstancePicker(vm, s.instances, window)
            is SyncStep.Planning -> Loading("Vergleiche mit ${s.instance.name} …")
            is SyncStep.Review -> Review(vm, s.instance, s.plan, s.overwrite)
            is SyncStep.Applying -> Applying(s)
            is SyncStep.Done -> {
                val r = s.result
                CenteredMessage(
                    if (r.errors.isEmpty()) "${s.instance.name} ist synchronisiert" else "Mit Fehlern abgeschlossen",
                    buildString {
                        append("${r.written} geschrieben, ${r.removed} entfernt")
                        if (r.skipped > 0) append(", ${r.skipped} übersprungen")
                        append(".")
                        r.errors.forEach { append("\n⚠ $it") }
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.backupDir?.let { dir -> OutlinedButton(onClick = { onReveal(dir) }) { Text("Backup öffnen") } }
                        OutlinedButton(onClick = { onReveal(s.instance.gameDir) }) { Text("Instanz öffnen") }
                        Button(onClick = onClose) { Text("Fertig") }
                    }
                }
            }
            is SyncStep.Failed -> CenteredMessage("Synchronisieren fehlgeschlagen", s.message) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::chooseOther) { Text("Andere Instanz") }
                    if (s.instance != null) Button(onClick = vm::replan) { Text("Erneut versuchen") }
                }
            }
        }
    }
}

@Composable
private fun Loading(text: String) {
    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, color = AppTheme.extra.muted)
    }
}

@Composable
private fun InstancePicker(vm: SyncViewModel, instances: List<GameInstance>, window: Frame?) {
    val extra = AppTheme.extra
    val packMc = vm.pack.mcVersions.firstOrNull()
    val packLoader = vm.pack.loaders.firstOrNull()?.name
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Wähle die Instanz, in die das Pack geschrieben wird.", color = extra.muted, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { FolderPicker.pick("Instanz- oder .minecraft-Ordner wählen", window)?.let(vm::pickFolder) }) {
                Text("Anderer Ordner …")
            }
        }
        if (instances.isEmpty()) {
            Text(
                "Keine Instanzen von Prism Launcher, CurseForge oder der Modrinth App gefunden. Lege dort eine Instanz an oder wähle einen Ordner.",
                color = extra.subtle, style = MaterialTheme.typography.bodySmall,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LauncherKind.entries.forEach { launcher ->
                val group = instances.filter { it.launcher == launcher }
                if (group.isEmpty()) return@forEach
                item(key = launcher.name) {
                    Text(launcher.displayName.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.subtle,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                items(group, key = { it.root.toString() }) { inst ->
                    val matches = (inst.mcVersion == null || inst.mcVersion == packMc) && (inst.loader == null || inst.loader == packLoader)
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)
                            .clickable { vm.select(inst) }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InitialsAvatar(inst.name, 36.dp, 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(inst.name, fontWeight = FontWeight.Medium)
                            Text(inst.gameDir.toString(), style = MaterialTheme.typography.bodySmall, color = extra.subtle,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val meta = listOfNotNull(inst.mcVersion, inst.loader?.let { dev.modmanager.core.model.Loader(it, "").displayName }).joinToString(" · ")
                        if (meta.isNotEmpty()) Pill(meta, if (matches) extra.muted else extra.warning)
                        if (!matches) {
                            Spacer(Modifier.width(6.dp))
                            WithTooltip("Passt nicht zum Pack ($packMc · $packLoader)") { Text("⚠", color = extra.warning) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Review(vm: SyncViewModel, instance: GameInstance, plan: SyncPlan, overwrite: Set<String>) {
    val extra = AppTheme.extra
    val visible = plan.changes.filter { it.kind != ChangeKind.UNCHANGED }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(instance.name, style = MaterialTheme.typography.titleMedium)
                Text("${instance.launcher.displayName} · ${instance.gameDir}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
            TextButton(onClick = vm::chooseOther) { Text("Andere Instanz") }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("${plan.count(ChangeKind.NEW)} neu", MaterialTheme.colorScheme.secondary, filled = true)
            Pill("${plan.count(ChangeKind.UPDATED)} aktualisiert", MaterialTheme.colorScheme.primary, filled = true)
            Pill("${plan.count(ChangeKind.REMOVED)} entfernt", MaterialTheme.colorScheme.error, filled = true)
            if (plan.count(ChangeKind.CONFLICT) > 0) Pill("${plan.count(ChangeKind.CONFLICT)} Konflikte", extra.warning, filled = true)
            if (plan.count(ChangeKind.MANUAL) > 0) Pill("${plan.count(ChangeKind.MANUAL)} manuell", extra.warning, filled = true)
            Pill("${plan.count(ChangeKind.UNCHANGED)} unverändert", extra.muted)
        }
        plan.warnings.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = extra.warning, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.weight(1f)) {
            if (visible.isEmpty()) CenteredMessage("Alles aktuell", "Die Instanz entspricht bereits dem Pack.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(visible, key = { it.kind.name + it.relPath }) { ChangeRow(it, it.relPath in overwrite) { vm.toggleOverwrite(it.relPath) } }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Ersetzte und entfernte Dateien werden nach .modmanager/backup verschoben.",
                style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.weight(1f),
            )
            Button(onClick = vm::apply, enabled = plan.actionable.any { it.kind != ChangeKind.CONFLICT } || overwrite.isNotEmpty()) {
                Text("Synchronisieren")
            }
        }
    }
}

@Composable
private fun ChangeRow(change: SyncChange, overwrite: Boolean, onToggle: () -> Unit) {
    val extra = AppTheme.extra
    val (label, color) = when (change.kind) {
        ChangeKind.NEW -> "Neu" to MaterialTheme.colorScheme.secondary
        ChangeKind.UPDATED -> "Aktualisiert" to MaterialTheme.colorScheme.primary
        ChangeKind.REMOVED -> "Entfernt" to MaterialTheme.colorScheme.error
        ChangeKind.CONFLICT -> "Konflikt" to extra.warning
        ChangeKind.MANUAL -> "Manuell" to extra.warning
        ChangeKind.UNCHANGED -> "" to Color.Unspecified
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(96.dp)) { Pill(label, color, filled = true) }
        Column(Modifier.weight(1f)) {
            Text(change.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = when {
                change.kind == ChangeKind.UPDATED && change.oldRelPath != null && change.oldRelPath != change.relPath ->
                    "${change.oldRelPath.orEmpty().substringAfterLast('/')} → ${change.relPath.substringAfterLast('/')}"
                change.kind == ChangeKind.CONFLICT -> "In der Instanz geändert. Wird nur überschrieben, wenn ausgewählt."
                change.kind == ChangeKind.MANUAL -> "Von CurseForge für Drittanbieter gesperrt: manuell nach ${change.relPath} legen."
                else -> change.relPath
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (change.kind == ChangeKind.CONFLICT) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(overwrite, { onToggle() }, Modifier.size(28.dp))
                Text("Überschreiben", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

@Composable
private fun Applying(s: SyncStep.Applying) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Schreibe in ${s.instance.name} …", style = MaterialTheme.typography.titleMedium)
        if (s.total > 0) {
            LinearProgressIndicator(progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) }, modifier = Modifier.width(420.dp))
            Text("%.1f / %.1f MB".format(s.done / 1e6, s.total / 1e6), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        } else {
            LinearProgressIndicator(Modifier.width(420.dp))
        }
    }
}
