package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.git.FileChange
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.GitState
import dev.visualpakku.desktop.state.GitViewModel
import dev.visualpakku.desktop.state.GitViewModel.SaveState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.core.instances.LauncherKind
import kotlinx.coroutines.delay

/**
 * Saving the pack's unsaved changes as a version, as a wizard: say what changed, watch it save
 * (the XP bar), then bring it into the linked instance. Opened from "Save version" on the pack.
 */
@Composable
fun SaveVersionScreen(
    vm: GitViewModel, packName: String, canUpload: Boolean,
    instanceName: String?, launcher: LauncherKind?, instanceNeeds: Int?,
    onSync: () -> Unit, onOpenHistory: () -> Unit, onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    val git by vm.state.collectAsState()
    val save by vm.save.collectAsState()
    DisposableEffect(vm) { vm.resetSave(); onDispose { vm.resetSave() } }
    var message by remember { mutableStateOf("") }
    // prefilled from what the changes do; typing first wins
    LaunchedEffect(vm) { vm.suggestedMessage()?.let { m -> if (message.isEmpty()) message = m } }
    var instanceStep by remember { mutableStateOf(false) }
    // saved: let the bar top up and the check pop, then move on
    LaunchedEffect(save) { if (save is SaveState.Saved) { delay(1600); instanceStep = true } }
    val status = (git as? GitState.Ready)?.status
    val step = when {
        instanceStep -> 2
        save !is SaveState.Idle -> 1
        else -> 0
    }
    WizardScreen(
        tr("Save version", "Version sichern"),
        listOf(tr("What changed", "Was sich geändert hat"), tr("Save", "Sichern"), tr("Update instance", "Instanz aktualisieren")),
        step, packName, onBack = onClose, onCancel = null,
    ) {
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { with(Motion) { fadeThrough(1) } }) { s ->
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).centered(720.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (s) {
                        0 -> {
                            val changes = status?.changes.orEmpty()
                            Text(trn(changes.size, "1 unsaved change", "${changes.size} unsaved changes", "1 ungesicherte Änderung", "${changes.size} ungesicherte Änderungen"),
                                color = extra.muted)
                            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().panel(), contentPadding = PaddingValues(vertical = 8.dp)) {
                                items(changes.entries.sortedBy { it.key }, key = { it.key }) { (path, change) ->
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        val (label, color) = when (change) {
                                            FileChange.ADDED, FileChange.UNTRACKED -> tr("new", "neu") to MaterialTheme.colorScheme.secondary
                                            FileChange.MODIFIED -> tr("modified", "geändert") to MaterialTheme.colorScheme.primary
                                            FileChange.REMOVED -> tr("deleted", "gelöscht") to MaterialTheme.colorScheme.error
                                            FileChange.CONFLICT -> tr("conflict", "Konflikt") to extra.warning
                                        }
                                        Pill(label, color, filled = true)
                                        Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            TextInput(message, { message = it }, placeholder = tr("What changed? e.g. Updated Sodium", "Was hat sich geändert? z. B. Sodium aktualisiert"))
                            if (!canUpload && status?.remoteUrl != null) Text(tr("Sign in with GitHub in Settings to upload versions.", "Zum Hochladen in den Einstellungen mit GitHub anmelden."),
                                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                        1 -> NextCard(Icons.GitCommitHorizontal, tr("Save as a version", "Als Version sichern"), done = save is SaveState.Saved) {
                            when (val sv = save) {
                                SaveState.Rejected -> {
                                    Text(tr("Saved here, but not uploaded: someone uploaded newer versions in the meantime.",
                                        "Hier gesichert, aber nicht hochgeladen: Jemand hat inzwischen neuere Versionen hochgeladen."), color = extra.warning)
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        BlockButton(onClick = { vm.getNewThenUpload(); instanceStep = true }) {
                                            IconLabel(Icons.RefreshCw, tr("Get the new versions, then upload", "Neue Versionen holen, dann hochladen"))
                                        }
                                        TextLink(tr("Open History", "Verlauf öffnen"), onOpenHistory, color = extra.muted)
                                        Spacer(Modifier.weight(1f))
                                        TextLink(tr("Skip", "Überspringen"), { instanceStep = true }, color = extra.muted)
                                    }
                                }
                                else -> SaveProgress(saving = sv is SaveState.Saving, saved = sv is SaveState.Saved,
                                    label = when (sv) {
                                        is SaveState.Saving -> sv.label
                                        is SaveState.Saved -> if (sv.pushed) tr("Saved and uploaded.", "Gesichert und hochgeladen.") else tr("Saved.", "Gesichert.")
                                        else -> ""
                                    })
                            }
                        }
                        else -> if (instanceName != null && instanceNeeds == 0)
                            CenteredMessage(tr("$instanceName is up to date", "$instanceName ist aktuell"), icon = Icons.Check)
                        else UpdateInstanceCard(instanceName, launcher, onSync)
                    }
                }
                WizardActions {
                    when (s) {
                        0 -> {
                            val online = status?.remoteUrl != null && status.hasUpstream
                            val upload = online && canUpload
                            val can = message.isNotBlank() && status?.changes?.isNotEmpty() == true
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (upload) TextLink(tr("Save without uploading", "Ohne Hochladen sichern"), { vm.saveVersion(message.trim(), andPush = false) }, enabled = can)
                                BlockButton(enabled = can, onClick = { vm.saveVersion(message.trim(), andPush = upload) }) {
                                    IconLabel(Icons.Check, if (upload) tr("Save and upload", "Sichern und hochladen") else tr("Save version", "Version sichern"))
                                }
                            }
                        }
                        else -> BlockButton(variant = BlockVariant.Secondary, enabled = save !is SaveState.Saving, onClick = onClose) {
                            IconLabel(Icons.Check, tr("Done", "Fertig"))
                        }
                    }
                }
            }
        }
    }
}
