package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 * Create / Import → Download from GitHub → paste link.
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
    val message = S.heres(packName, webUrl)

    Modal(onDismiss, width = 560.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
            Text(S.sharePackName(packName), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            when {
                repo == null && signedIn -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                repo != null -> Pill(if (repo.isPrivate) S.privateLower else S.publicLower, extra.muted)
            }
        }

        // the link
        Row(
            Modifier.fillMaxWidth().card().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SelectionContainer(Modifier.weight(1f)) { Text(webUrl, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
            BlockButton(variant = BlockVariant.Secondary, onClick = { copy(webUrl); copied = "link" }) {
                IconLabel(if (copied == "link") Icons.Check else Icons.Link2, if (copied == "link") S.copied else S.copyLink)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockButton(onClick = { copy(message); copied = "message" }) {
                IconLabel(if (copied == "message") Icons.Check else Icons.FileDiff, if (copied == "message") S.copied else S.copyMessage)
            }
            BlockButton(variant = BlockVariant.Secondary, onClick = { onOpenUrl(webUrl) }) { IconLabel(Icons.ExternalLink, S.openGitHubAuf) }
        }
        HorizontalDivider()

        // invite (private repos need it; for public ones it grants push access)
        Text(S.inviteRepository, fontWeight = FontWeight.SemiBold)
        if (!signedIn) {
            Text(S.signGitHubSettings, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        } else {
            Text(
                if (repo?.isPrivate == true) S.repositoryPrivate
                else S.invited,
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(username, { username = it; inviteResult = null }, Modifier.weight(1f), placeholder = S.gitHubUsername)
                BlockButton(enabled = username.isNotBlank() && !inviting, onClick = {
                    inviting = true
                    scope.launch {
                        val error = onInvite(username)
                        inviteResult = if (error == null) true to S.invitation(username.trim().removePrefix("@")) else false to error
                        if (error == null) username = ""
                        inviting = false
                    }
                }) {
                    if (inviting) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(S.invite)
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
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(S.close) }
        }
    }
}

@Composable
private fun HorizontalDivider() = androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
