package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.git.GitHubRepo
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private fun copy(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

/**
 * Share a pack's GitHub repository: copy the link (or a ready-made message), open it, and invite
 * people by GitHub username (needed for private repos). The friend imports it via
 * Create / Import → Clone from GitHub → paste link.
 */
@Composable
fun ShareDialog(
    packName: String,
    webUrl: String,
    /** Repo details (null while loading or when not signed in). */
    repo: GitHubRepo?,
    signedIn: Boolean,
    onInvite: suspend (String) -> String?,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val extra = AppTheme.extra
    var copied by remember { mutableStateOf<String?>(null) }
    var username by remember { mutableStateOf("") }
    var inviting by remember { mutableStateOf(false) }
    var inviteResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()
    val message = tr(
        "Here's our modpack \"$packName\": $webUrl\nOpen Visual Pakku → Create / Import → Clone from GitHub, paste the link.",
        "Hier ist unser Modpack „$packName“: $webUrl\nIn Visual Pakku: Erstellen / Importieren → Von GitHub klonen, Link einfügen.",
    )

    Modal(onDismiss, width = 560.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
            Text(tr("Share $packName", "$packName teilen"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            when {
                repo == null && signedIn -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                repo != null -> Pill(if (repo.isPrivate) tr("private", "privat") else tr("public", "öffentlich"), extra.muted)
            }
        }

        // the link
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SelectionContainer(Modifier.weight(1f)) { Text(webUrl, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
            BlockButton(variant = BlockVariant.Secondary, onClick = { copy(webUrl); copied = "link" }) {
                IconLabel(if (copied == "link") Icons.Check else Icons.Link2, if (copied == "link") tr("Copied", "Kopiert") else tr("Copy link", "Link kopieren"))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockButton(onClick = { copy(message); copied = "message" }) {
                IconLabel(if (copied == "message") Icons.Check else Icons.FileDiff, if (copied == "message") tr("Copied", "Kopiert") else tr("Copy message with how-to", "Nachricht mit Anleitung kopieren"))
            }
            BlockButton(variant = BlockVariant.Secondary, onClick = { onOpenUrl(webUrl) }) { IconLabel(Icons.ExternalLink, tr("Open on GitHub", "Auf GitHub öffnen")) }
        }
        Text(tr("Your friend opens Visual Pakku → Create / Import → Clone from GitHub and pastes the link.",
            "Dein Kollege öffnet Visual Pakku → Erstellen / Importieren → Von GitHub klonen und fügt den Link ein."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)

        HorizontalDivider()

        // invite (private repos need it; for public ones it grants push access)
        Text(tr("Invite to the repository", "Zum Repo einladen"), fontWeight = FontWeight.SemiBold)
        if (!signedIn) {
            Text(tr("Sign in with GitHub (Settings) to invite people.", "Mit GitHub anmelden (Einstellungen), um Leute einzuladen."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        } else {
            Text(
                if (repo?.isPrivate == true) tr("The repository is private: your friend needs an invitation to clone it.", "Das Repo ist privat: Dein Kollege braucht eine Einladung, um es zu klonen.")
                else tr("Optional: invited people can also push changes.", "Optional: Eingeladene können auch Änderungen pushen."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(username, { username = it; inviteResult = null }, Modifier.weight(1f), placeholder = tr("GitHub username", "GitHub-Name"))
                BlockButton(enabled = username.isNotBlank() && !inviting, onClick = {
                    inviting = true
                    scope.launch {
                        val error = onInvite(username)
                        inviteResult = if (error == null) true to tr("Invitation sent to @${username.trim().removePrefix("@")}.", "Einladung an @${username.trim().removePrefix("@")} geschickt.") else false to error
                        if (error == null) username = ""
                        inviting = false
                    }
                }) {
                    if (inviting) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Invite", "Einladen"))
                }
            }
            inviteResult?.let { (ok, text) ->
                if (ok) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                } else WarningText(text, color = MaterialTheme.colorScheme.error)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Close", "Schließen")) }
        }
    }
}

@Composable
private fun HorizontalDivider() = androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
