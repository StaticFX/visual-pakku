package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

sealed interface ResyncState {
    data object Searching : ResyncState
    data class Ready(val result: ResyncResult) : ResyncState
    data class Failed(val message: String) : ResyncState
}

fun resyncLabel(f: ResyncFinding): String = when (f) {
    is ResyncFinding.LocalFileOnPlatform -> tr("Link ${f.fileName} to ${f.name}", "${f.fileName} mit ${f.name} verknüpfen")
    is ResyncFinding.AlsoOnPlatform -> tr("Add ${f.platform.displayName} as a source for ${f.name}", "${f.platform.displayName} als Quelle für ${f.name} ergänzen")
}

/** Results of "Find sources": pick which links to stage in the change manager. */
@Composable
fun ResyncDialog(state: ResyncState, onStage: (List<ResyncFinding>) -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    var selected by remember(state) { mutableStateOf((state as? ResyncState.Ready)?.result?.findings?.map { it.key }?.toSet().orEmpty()) }
    Modal(onDismiss, width = 620.dp) {
        Text(tr("Find sources", "Quellen suchen"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Checks local files against Modrinth and CurseForge by checksum, and looks for projects on the pack's other platforms.",
            "Prüft lokale Dateien per Prüfsumme gegen Modrinth und CurseForge und sucht Projekte auf den anderen Plattformen des Packs."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        when (state) {
            ResyncState.Searching -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(tr("Searching …", "Suche …"), color = extra.muted)
            }
            is ResyncState.Failed -> WarningText(state.message, color = MaterialTheme.colorScheme.error)
            is ResyncState.Ready -> {
                state.result.notes.forEach { WarningText(it) }
                val findings = state.result.findings
                if (findings.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                    Text(tr("Nothing new: every file already has the best source we can find.", "Nichts Neues: Jede Datei hat schon die beste Quelle, die wir finden."), color = extra.muted)
                } else LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(findings, key = { it.key }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card)
                                .clickable { selected = if (f.key in selected) selected - f.key else selected + f.key }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(f.key in selected, { selected = if (it) selected + f.key else selected - f.key })
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when (f) {
                                        is ResyncFinding.LocalFileOnPlatform -> tr("Local file ${f.fileName} is on a platform: becomes a normal project", "Lokale Datei ${f.fileName} liegt auf einer Plattform: wird ein normales Projekt")
                                        is ResyncFinding.AlsoOnPlatform -> tr("Also on ${f.platform.displayName}" + (if (f.foundName != f.name) " as \"${f.foundName}\"" else ""), "Auch auf ${f.platform.displayName}" + (if (f.foundName != f.name) " als „${f.foundName}“" else ""))
                                    },
                                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 2,
                                )
                            }
                            when (f) {
                                is ResyncFinding.LocalFileOnPlatform -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OriginBadge(Origin.LOCAL_FILE); AppIcon(Icons.ChevronRight, extra.subtle, 12.dp); OriginBadges(f.platforms.map(Origin::of))
                                }
                                is ResyncFinding.AlsoOnPlatform -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AppIcon(Icons.Plus, extra.subtle, 12.dp); OriginBadge(Origin.of(f.platform))
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Close", "Schließen")) }
            val ready = state as? ResyncState.Ready
            if (ready != null && ready.result.findings.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                BlockButton(enabled = selected.isNotEmpty(), onClick = { onStage(ready.result.findings.filter { it.key in selected }) }) {
                    IconLabel(Icons.Pickaxe, trn(selected.size, "Add 1 to changes", "Add ${selected.size} to changes", "1 zu den Änderungen", "${selected.size} zu den Änderungen"))
                }
            }
        }
    }
}
