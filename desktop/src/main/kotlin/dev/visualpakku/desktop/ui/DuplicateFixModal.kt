package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import dev.visualpakku.desktop.theme.Spacing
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
            Text(S.modsInstalledTwiceMods(duplicates.size),
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconAction(Icons.X, S.close, onClick = onClose)
        }
        Text(S.chooseFileKeep,
            color = extra.muted)
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            duplicates.forEach { d ->
                SurfaceCard(title = d.modId, contentPadding = PaddingValues(Spacing.sm)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        d.files.forEach { f -> FileChoice(gameDir, f, selected = keep[d.modId] == f, fromPack = f in packFiles) { keep[d.modId] = f } }
                    }
                }
            }
        }
        if (duplicates.any { d -> keep[d.modId] !in packFiles && d.files.any { it in packFiles } }) {
            WarningText(S.keepFile)
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.cancel) }
            BlockButton(enabled = !busy && toRemove.isNotEmpty(), onClick = {
                busy = true
                scope.launch {
                    error = onRemove(toRemove)
                    busy = false
                    if (error == null) onClose()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else IconLabel(Icons.Trash2, S.removeFiles(toRemove.size))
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
            java.time.format.DateTimeFormatter.ofPattern(S.mMM)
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
        if (fromPack) Pill(S.fromPack, MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(if (selected) S.keep else S.removeLower, style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.width(72.dp))
    }
}
