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
            Row(
                Modifier.fillMaxWidth().panel().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(format.displayName, fontWeight = FontWeight.SemiBold, color = if (available) MaterialTheme.colorScheme.onSurface else extra.subtle)
                    Text(
                        if (available) format.description else (vm.pack.target?.displayName ?: "").let { t -> tr("Not available for a $t pack.", "Nicht verfügbar für ein $t-Pack.") },
                        style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    )
                }
                Spacer(Modifier.width(12.dp))
                BlockButton(onClick = { vm.export(format) }, enabled = available && state !is ExportState.Running,
                    variant = if (format == vm.formats.firstOrNull()) BlockVariant.Primary else BlockVariant.Secondary) {
                    if (running) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    if (!running) { AppIcon(Icons.Download); Spacer(Modifier.width(8.dp)) }
                    Text(if (running) tr("Exporting …", "Exportiere …") else tr("Export", "Exportieren"))
                }
            }
        }

        when (val s = state) {
            is ExportState.Done -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(Icons.Check, MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text("${s.result.file.fileName} exportiert", color = MaterialTheme.colorScheme.secondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onReveal(s.result.file.parent) }) { Text(tr("Open folder", "Ordner öffnen")) }
                }
                s.result.warnings.forEach { WarningText(it) }
            }
            is ExportState.Failed -> Text(tr("Export failed: ${s.message}", "Export fehlgeschlagen: ${s.message}"), color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }
}
