package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.update.AppVersion
import dev.visualpakku.core.update.AvailableUpdate
import dev.visualpakku.core.update.UpdatePlatform
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.state.UpdateState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons


@Composable
private fun ReleaseNotes(update: AvailableUpdate, onDismiss: () -> Unit, onOpenUrl: (String) -> Unit) {
    Modal(onDismiss, width = 600.dp) {
        Text(update.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            update.notes.lines().forEach { raw ->
                val line = raw.trimEnd()
                when {
                    line.isBlank() -> Spacer(Modifier.height(4.dp))
                    line.startsWith("#") -> Text(line.trimStart('#', ' '), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp))
                    line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> Row {
                        Text("•  ", color = MaterialTheme.colorScheme.primary)
                        Text(line.trimStart().drop(2).replace("**", ""), style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> Text(line.replace("**", ""), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onOpenUrl(update.pageUrl) }) { IconLabel(Icons.ExternalLink, tr("Open on GitHub", "Auf GitHub öffnen")) }
            Spacer(Modifier.weight(1f))
            BlockButton(onClick = onDismiss, variant = BlockVariant.Secondary) { Text(tr("Close", "Schließen")) }
        }
    }
}

/** "Updates" block for the settings dialog. */
@Composable
fun UpdateSettings(state: UpdateState, autoCheck: Boolean, onAutoCheck: (Boolean) -> Unit, onCheck: () -> Unit) {
    val extra = AppTheme.extra
    FieldLabel(tr("Updates", "Updates"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(tr("Version ${AppVersion.current}", "Version ${AppVersion.current}"))
            Text(
                when (state) {
                    UpdateState.Checking -> tr("Checking …", "Prüfe …")
                    UpdateState.UpToDate -> tr("You're up to date.", "Du bist auf dem neuesten Stand.")
                    is UpdateState.Available -> tr("Version ${state.update.version} is available (see the banner at the top).", "Version ${state.update.version} ist verfügbar (siehe Banner oben).")
                    is UpdateState.Downloading -> tr("Downloading ${state.update.version} …", "Lade ${state.update.version} …")
                    is UpdateState.Ready -> tr("${state.update.version} is downloaded and ready to install.", "${state.update.version} ist geladen und bereit.")
                    is UpdateState.Failed -> state.message
                    UpdateState.Idle -> tr("Updates come from the GitHub releases of Visual Pakku.", "Updates kommen aus den GitHub-Releases von Visual Pakku.")
                },
                style = MaterialTheme.typography.bodySmall,
                color = when (state) {
                    UpdateState.UpToDate, is UpdateState.Available, is UpdateState.Ready -> MaterialTheme.colorScheme.primary
                    is UpdateState.Failed -> MaterialTheme.colorScheme.error
                    else -> extra.subtle
                },
            )
        }
        BlockButton(onClick = onCheck, variant = BlockVariant.Secondary, enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading) {
            if (state is UpdateState.Checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else Text(tr("Check now", "Jetzt prüfen"))
        }
    }
    // the checkbox's touch padding would indent it; pull it back to the text edge
    Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(autoCheck, onAutoCheck)
        Text(tr("Check for updates automatically", "Automatisch nach Updates suchen"), color = extra.muted)
    }
}

/**
 * The update control in the top bar: "Update 1.2.0" → a click downloads in the background (the chip
 * shows the progress) → "Restart to update" installs it and starts the new version.
 */
@Composable
fun UpdateChip(
    state: UpdateState, canInstall: Boolean,
    onStart: () -> Unit, onCancel: () -> Unit, onRestart: () -> Unit, onSkip: () -> Unit, onOpenUrl: (String) -> Unit,
    initiallyOpen: Boolean = false,
) {
    val update = when (state) {
        is UpdateState.Available -> state.update
        is UpdateState.Downloading -> state.update
        is UpdateState.Ready -> state.update
        is UpdateState.Failed -> state.update
        else -> null
    } ?: return
    val extra = AppTheme.extra
    var open by remember { mutableStateOf(initiallyOpen) }
    var notesOpen by remember { mutableStateOf(false) }
    val accent = when (state) {
        is UpdateState.Failed -> MaterialTheme.colorScheme.error
        is UpdateState.Ready -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }
    Box(Modifier.padding(end = 10.dp)) {
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(accent.copy(alpha = 0.16f))
                .clickable { if (state is UpdateState.Ready && canInstall) onRestart() else open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            when (state) {
                is UpdateState.Downloading -> {
                    val p by animateFloatAsState(state.progress ?: 0f, tween(200))
                    CircularProgressIndicator(progress = { p }, modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = accent)
                    Text(state.progress?.let { tr("Updating ${(it * 100).toInt()} %", "Update ${(it * 100).toInt()} %") } ?: tr("Updating …", "Update …"),
                        style = MaterialTheme.typography.labelMedium, color = accent)
                }
                is UpdateState.Ready -> {
                    AppIcon(Icons.RefreshCw, accent, 13.dp)
                    Text(if (canInstall) tr("Restart to update", "Neu starten für Update") else tr("Update ready", "Update bereit"), style = MaterialTheme.typography.labelMedium, color = accent)
                }
                is UpdateState.Failed -> {
                    AppIcon(Icons.TriangleAlert, accent, 13.dp)
                    Text(tr("Update failed", "Update fehlgeschlagen"), style = MaterialTheme.typography.labelMedium, color = accent)
                }
                else -> {
                    AppIcon(Icons.ArrowUp, accent, 13.dp)
                    Text(tr("Update ${update.version}", "Update ${update.version}"), style = MaterialTheme.typography.labelMedium, color = accent)
                }
            }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.width(340.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(update.title, fontWeight = FontWeight.SemiBold)
                Text(tr("You have ${AppVersion.current}.", "Du hast ${AppVersion.current}."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                (state as? UpdateState.Failed)?.let { WarningText(it.message, color = MaterialTheme.colorScheme.error) }
                // the first lines of the notes, the rest in "What's new"
                val lines = update.notes.lines().map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") }.take(4)
                lines.forEach { l -> Text("•  " + l.drop(2).replace("**", "").substringBefore(": ").take(80), style = MaterialTheme.typography.bodySmall) }
                if (update.notes.isNotBlank()) TextButton(onClick = { open = false; notesOpen = true }, contentPadding = PaddingValues(0.dp)) {
                    Text(tr("All release notes", "Alle Release Notes"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        state is UpdateState.Downloading -> TextButton(onClick = { onCancel(); open = false }) { Text(tr("Cancel", "Abbrechen")) }
                        !canInstall || update.asset == null -> BlockButton(onClick = { onOpenUrl(update.pageUrl); open = false }) { IconLabel(Icons.ExternalLink, tr("Download page", "Download-Seite")) }
                        else -> BlockButton(onClick = { onStart(); open = false }) {
                            IconLabel(Icons.Download, if (state is UpdateState.Failed) tr("Try again", "Erneut versuchen") else tr("Update", "Aktualisieren"))
                        }
                    }
                    if (state is UpdateState.Available) TextButton(onClick = { onSkip(); open = false }) { Text(tr("Skip this version", "Überspringen")) }
                }
                if (canInstall && state !is UpdateState.Downloading) Text(
                    tr("Downloads in the background; then one click restarts into the new version. Your packs and settings stay.",
                        "Lädt im Hintergrund; danach startet ein Klick die neue Version. Packs und Einstellungen bleiben."),
                    style = MaterialTheme.typography.labelSmall, color = extra.subtle,
                )
            }
        }
    }
    if (notesOpen) ReleaseNotes(update, onDismiss = { notesOpen = false }, onOpenUrl = onOpenUrl)
}
