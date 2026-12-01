package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.desktop.state.ExportState
import dev.visualpakku.desktop.state.ExportViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path

@Composable
fun ExportPanel(vm: ExportViewModel, window: Frame?, onReveal: (Path) -> Unit) {
    val state by vm.state.collectAsState()
    val dir by vm.targetDir.collectAsState()
    val extra = AppTheme.extra

    Column(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FieldLabel(tr("Target folder", "Zielordner"))
            Spacer(Modifier.width(10.dp))
            Text(dir.toString(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            TextButton(onClick = { FolderPicker.pick(tr("Choose target folder", "Zielordner wählen"), window, dir)?.let(vm::setTargetDir) }) { Text(tr("Change …", "Ändern …")) }
        }

        ExportFormat.entries.forEach { format ->
            val available = format in vm.formats
            val running = (state as? ExportState.Running)?.format == format
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(format.displayName, fontWeight = FontWeight.SemiBold, color = if (available) MaterialTheme.colorScheme.onSurface else extra.subtle)
                    Text(
                        if (available) format.description else (vm.pack.target?.displayName ?: "").let { t -> tr("Not available for a $t pack.", "Nicht verfügbar für ein $t-Pack.") },
                        style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    )
                }
                Spacer(Modifier.width(12.dp))
                BlockButton(onClick = { vm.export(format) }, enabled = available && state !is ExportState.Running,
                    variant = BlockVariant.Secondary) {
                    if (running) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    if (!running) { AppIcon(Icons.Download); Spacer(Modifier.width(8.dp)) }
                    Text(if (running) tr("Exporting …", "Exportiere …") else tr("Export", "Exportieren"))
                }
            }
            // live: what it's doing right now, and how far along it is
            if (running) ExportProgressBar((state as ExportState.Running).progress)
            }
        }

        when (val s = state) {
            is ExportState.Done -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(Icons.Check, MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("${s.result.file.fileName} exported", "${s.result.file.fileName} exportiert"), color = MaterialTheme.colorScheme.secondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onReveal(s.result.file.parent) }) { Text(tr("Open folder", "Ordner öffnen")) }
                }
                s.result.warnings.forEach { WarningText(it) }
            }
            is ExportState.Failed -> Text(tr("Export failed: ${s.message}", "Export fehlgeschlagen: ${s.message}"), color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }
}

/** The export's progress: a bar that eases along, and a line saying what's happening ("Downloading sodium.jar (12 of 40)"). */
@Composable
private fun ExportProgressBar(p: dev.visualpakku.core.export.ExportProgress?) {
    val extra = AppTheme.extra
    val fraction by androidx.compose.animation.core.animateFloatAsState(p?.fraction ?: 0f,
        androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (p?.phase) {
                    null, dev.visualpakku.core.export.ExportProgress.Phase.READING -> tr("Reading the pack …", "Lese das Pack …")
                    dev.visualpakku.core.export.ExportProgress.Phase.DOWNLOADING ->
                        p.current?.let { tr("Downloading $it", "Lade $it") } ?: tr("Downloading files …", "Lade Dateien …")
                    dev.visualpakku.core.export.ExportProgress.Phase.PACKING -> tr("Packing the file …", "Packe die Datei …")
                    dev.visualpakku.core.export.ExportProgress.Phase.COPYING -> tr("Copying it to the target folder …", "Kopiere sie in den Zielordner …")
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (p != null && p.total > 0 && p.phase == dev.visualpakku.core.export.ExportProgress.Phase.DOWNLOADING)
                Text(tr("${p.done} of ${p.total}", "${p.done} von ${p.total}"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }
}
