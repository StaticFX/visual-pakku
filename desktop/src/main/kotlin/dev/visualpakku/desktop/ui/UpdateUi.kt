package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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

private val isMac = UpdatePlatform.current().let { it == UpdatePlatform.MAC_ARM || it == UpdatePlatform.MAC_INTEL }

/** Slim bar under the top bar: new version → download progress → install. */
@Composable
fun UpdateBanner(
    state: UpdateState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val update = when (state) {
        is UpdateState.Available -> state.update
        is UpdateState.Downloading -> state.update
        is UpdateState.Ready -> state.update
        is UpdateState.Failed -> state.update
        else -> null
    } ?: return
    val extra = AppTheme.extra
    var notesOpen by remember { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(Icons.Sparkles, MaterialTheme.colorScheme.primary, 16.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    when (state) {
                        is UpdateState.Ready -> tr("Visual Pakku ${update.version} is ready to install", "Visual Pakku ${update.version} ist bereit zur Installation")
                        else -> tr("Visual Pakku ${update.version} is available", "Visual Pakku ${update.version} ist verfügbar")
                    },
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                )
                Text(
                    when (state) {
                        is UpdateState.Ready -> if (isMac) tr("Visual Pakku closes and the disk image opens. Drag Visual Pakku into Applications to replace this version.",
                            "Visual Pakku wird beendet und das Disk-Image geöffnet. Zieh Visual Pakku in Programme, um diese Version zu ersetzen.")
                            else tr("Visual Pakku closes and the installer updates it. Your packs and settings stay.",
                                "Visual Pakku wird beendet und der Installer aktualisiert es. Packs und Einstellungen bleiben.")
                        is UpdateState.Failed -> state.message
                        else -> tr("You have ${AppVersion.current}. Your packs and settings stay as they are.",
                            "Du hast ${AppVersion.current}. Packs und Einstellungen bleiben, wie sie sind.")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is UpdateState.Failed) MaterialTheme.colorScheme.error else extra.muted,
                )
            }
            if (update.notes.isNotBlank()) TextButton(onClick = { notesOpen = true }) { Text(tr("What's new", "Was ist neu")) }
            when (state) {
                is UpdateState.Downloading -> {
                    val p by animateFloatAsState(state.progress ?: 0f, tween(200))
                    Box(Modifier.width(160.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                        Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                    }
                    Text(state.progress?.let { "${(it * 100).toInt()} %" } ?: "…", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.width(40.dp))
                    TextButton(onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) }
                }
                is UpdateState.Ready -> BlockButton(onClick = onInstall) {
                    IconLabel(Icons.RefreshCw, if (isMac) tr("Quit & open installer", "Beenden & Installer öffnen") else tr("Install & restart", "Installieren & neu starten"))
                }
                else -> {
                    if (state is UpdateState.Available) TextButton(onClick = onSkip) { Text(tr("Skip this version", "Version überspringen")) }
                    TextButton(onClick = onLater) { Text(tr("Later", "Später")) }
                    if (update.asset != null) BlockButton(onClick = onDownload) {
                        IconLabel(Icons.Download, if (state is UpdateState.Failed) tr("Try again", "Erneut versuchen") else tr("Update", "Aktualisieren"))
                    } else BlockButton(onClick = { onOpenUrl(update.pageUrl) }) { IconLabel(Icons.ExternalLink, tr("Download page", "Download-Seite")) }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
    if (notesOpen) ReleaseNotes(update, onDismiss = { notesOpen = false }, onOpenUrl = onOpenUrl)
}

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
