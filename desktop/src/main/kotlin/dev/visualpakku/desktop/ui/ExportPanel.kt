package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import dev.visualpakku.core.export.ExportProgress

@Composable
fun ExportPanel(vm: ExportViewModel, window: Frame?, onReveal: (Path) -> Unit) {
    val state by vm.state.collectAsState()
    val dir by vm.targetDir.collectAsState()
    val extra = AppTheme.extra

    Column(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FieldLabel(S.target)
            Spacer(Modifier.width(10.dp))
            Text(dir.toString(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            TextLink(S.changeDotsAendern, { FolderPicker.pick(S.chooseTarget, window, dir)?.let(vm::setTargetDir) })
        }

        ExportFormat.entries.forEach { format ->
            val available = format in vm.formats
            val running = (state as? ExportState.Running)?.format == format
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(format.displayName, fontWeight = FontWeight.SemiBold, color = if (available) MaterialTheme.colorScheme.onSurface else extra.subtle)
                    Text(
                        if (available) format.description else (vm.pack.target?.displayName ?: "").let { t -> S.notAvailablePack(t) },
                        style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    )
                }
                Spacer(Modifier.width(12.dp))
                BlockButton(onClick = { vm.export(format) }, enabled = available && state !is ExportState.Running,
                    variant = BlockVariant.Secondary) {
                    if (running) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    if (!running) { AppIcon(Icons.Download); Spacer(Modifier.width(8.dp)) }
                    Text(if (running) S.exporting else S.export)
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
                    Text(S.exported(s.result.file.fileName), color = MaterialTheme.colorScheme.secondary, modifier = Modifier.weight(1f))
                    TextLink(S.openFolder, { onReveal(s.result.file.parent) })
                }
                s.result.warnings.forEach { WarningText(it) }
            }
            is ExportState.Failed -> Text(S.exportFailed(s.message), color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }
}

/** The export's progress: a bar that eases along, and a line saying what's happening ("Downloading example-mod.jar (12 of 40)"). */
@Composable
private fun ExportProgressBar(p: ExportProgress?) {
    val extra = AppTheme.extra
    val fraction by animateFloatAsState(p?.fraction ?: 0f,
        tween(Motion.MEDIUM, easing = Motion.Emphasized))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(2.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (p?.phase) {
                    null, ExportProgress.Phase.READING -> S.readingPack
                    ExportProgress.Phase.DOWNLOADING ->
                        p.current?.let { S.downloadingValue(it) } ?: S.downloadingFiles
                    ExportProgress.Phase.PACKING -> S.packingFile
                    ExportProgress.Phase.COPYING -> S.copyingTarget
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (p != null && p.total > 0 && p.phase == ExportProgress.Phase.DOWNLOADING)
                Text(S.pP2(p.done, p.total), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }
}
