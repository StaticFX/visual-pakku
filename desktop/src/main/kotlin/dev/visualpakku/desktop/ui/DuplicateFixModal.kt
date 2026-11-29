package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.sync.InstanceDuplicate
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime

/**
 * Mods that are in the instance twice, and nothing else: per mod, pick the file to keep; the
 * others go to the instance's backups (they can be put back from there).
 */
@Composable
fun DuplicateFixModal(
    duplicates: List<InstanceDuplicate>,
    gameDir: Path,
    /** Files the pack put there (the pack reinstalls its own file on the next update). */
    packFiles: Set<String>,
    /** Moves the given files to the backups; returns why it didn't work, or null. */
    onRemove: suspend (List<String>) -> String?,
    onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    // default: keep the pack's file, else the newest one
    val keep = remember(duplicates) {
        mutableStateMapOf<String, String>().apply {
            duplicates.forEach { d ->
                put(d.modId, d.files.firstOrNull { it in packFiles }
                    ?: d.files.maxByOrNull { f -> runCatching { gameDir.resolve(f).getLastModifiedTime().toMillis() }.getOrDefault(0L) } ?: d.files.first())
            }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val toRemove = duplicates.flatMap { d -> d.files.filter { it != keep[d.modId] } }

    Modal(onClose, width = 640.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(trn(duplicates.size, "1 mod is installed twice", "${duplicates.size} mods are installed twice",
                "1 Mod ist doppelt installiert", "${duplicates.size} Mods sind doppelt installiert"),
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
        }
        Text(tr("Choose the file to keep for each mod. The others are moved to the instance's backups, so nothing is lost.",
            "Wähle für jeden Mod die Datei, die bleiben soll. Die anderen kommen in die Sicherungen der Instanz, es geht nichts verloren."),
            color = extra.muted)
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            duplicates.forEach { d ->
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(d.modId, fontWeight = FontWeight.SemiBold)
                    d.files.forEach { f -> FileChoice(gameDir, f, selected = keep[d.modId] == f, fromPack = f in packFiles) { keep[d.modId] = f } }
                }
            }
        }
        if (duplicates.any { d -> keep[d.modId] !in packFiles && d.files.any { it in packFiles } }) {
            WarningText(tr("You keep a file that isn't the pack's: updating the instance puts the pack's file back.",
                "Du behältst eine Datei, die nicht die des Packs ist: Beim Aktualisieren der Instanz kommt die Datei des Packs zurück."))
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(enabled = !busy && toRemove.isNotEmpty(), onClick = {
                busy = true
                scope.launch {
                    error = onRemove(toRemove)
                    busy = false
                    if (error == null) onClose()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else IconLabel(Icons.Trash2, trn(toRemove.size, "Remove 1 file", "Remove ${toRemove.size} files", "1 Datei entfernen", "${toRemove.size} Dateien entfernen"))
            }
        }
    }
}

@Composable
private fun FileChoice(gameDir: Path, relPath: String, selected: Boolean, fromPack: Boolean, onSelect: () -> Unit) {
    val extra = AppTheme.extra
    val file = gameDir.resolve(relPath)
    val facts = remember(relPath) {
        if (!file.exists()) "" else listOf(
            "%.1f MB".format(file.fileSize() / 1_048_576.0),
            java.time.format.DateTimeFormatter.ofPattern(tr("MMM d, yyyy", "d. MMM yyyy"))
                .withLocale(java.util.Locale.forLanguageTag(dev.visualpakku.desktop.i18n.I18n.language.code))
                .format(file.getLastModifiedTime().toInstant().atZone(java.time.ZoneId.systemDefault())),
        ).joinToString("  ·  ")
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onSelect)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(relPath.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Text(facts, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        if (fromPack) Pill(tr("from the pack", "aus dem Pack"), MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(if (selected) tr("keep", "behalten") else tr("remove", "entfernen"), style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.width(72.dp))
    }
}
