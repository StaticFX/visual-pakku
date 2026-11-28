package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.state.FoundAccount
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Shown while the GitHub device flow runs: the code to enter on github.com. */
@Composable
fun GitHubLoginDialog(
    state: LoginState, onOpen: (String) -> Unit, onRetry: () -> Unit, onCancel: () -> Unit,
    onUseExisting: (FoundAccount) -> Unit = {}, onBrowserLogin: () -> Unit = {},
) {
    if (state == LoginState.Idle) return
    Modal(onCancel, width = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(10.dp))
            Text(tr("Sign in with GitHub", "Mit GitHub anmelden"), style = MaterialTheme.typography.titleLarge)
        }
        when (state) {
            is LoginState.Choosing -> ChooseLogin(state, onUseExisting, onBrowserLogin, onRetry)
            LoginState.Starting -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text(tr("Connecting to GitHub …", "Verbinde mit GitHub …"), color = AppTheme.extra.muted)
            }
            is LoginState.WaitingForUser -> {
                Text(tr("Enter this code on GitHub and confirm access:", "Gib diesen Code auf GitHub ein und bestätige den Zugriff:"), color = AppTheme.extra.muted)
                Box(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(state.code.userCode, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = {
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(state.code.userCode), null)
                    }) { IconLabel(Icons.Check, tr("Copy code", "Code kopieren")) }
                    BlockButton(onClick = { onOpen(state.code.verificationUri) }) {
                        IconLabel(Icons.ChevronRight, tr("Open GitHub", "GitHub öffnen"))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Waiting for confirmation …", "Warte auf Bestätigung …"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                }
            }
            is LoginState.Failed -> {
                WarningText(state.message)
                BlockButton(onClick = onRetry) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
            }
            LoginState.Idle -> Unit
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) }
        }
    }
}

@Composable
internal fun ChooseLogin(state: LoginState.Choosing, onUse: (FoundAccount) -> Unit, onBrowser: () -> Unit, onRetry: () -> Unit) {
    val extra = AppTheme.extra
    val found = state.found
    if (found == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Looking for a GitHub login on this computer …", "Suche eine GitHub-Anmeldung auf diesem Computer …"), color = extra.muted)
        }
        return
    }
    if (found.isNotEmpty()) {
        Text(tr("Found on this computer:", "Auf diesem Computer gefunden:"), color = extra.muted)
        found.forEach { a ->
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProjectIcon(a.user.avatarUrl, a.user.login, 36.dp, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text("@" + a.user.login, fontWeight = FontWeight.SemiBold)
                    Text(tr("from ${a.login.source.displayName}", "aus ${a.login.source.displayName}"),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                BlockButton(onClick = { onUse(a) }) { Text(tr("Use", "Verwenden")) }
            }
        }
    } else {
        Text(
            tr("No GitHub login found on this computer.", "Keine GitHub-Anmeldung auf diesem Computer gefunden."),
            fontWeight = FontWeight.SemiBold,
        )
        if (!state.browserAvailable) Text(
            tr("Sign in once with the GitHub CLI (gh auth login) or push any repository with git over HTTPS, then try again.",
                "Melde dich einmal mit der GitHub CLI an (gh auth login) oder pushe ein Repository mit git über HTTPS, dann erneut versuchen."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.browserAvailable) BlockButton(variant = if (found.isEmpty()) BlockVariant.Primary else BlockVariant.Secondary, onClick = onBrowser) {
            IconLabel(Icons.ExternalLink, tr("Sign in in the browser", "Im Browser anmelden"))
        }
        if (found.isEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = onRetry) { IconLabel(Icons.RefreshCw, tr("Search again", "Erneut suchen")) }
    }
    Text(
        tr("Visual Pakku uses the login for your pack repositories (list, clone, push). The token stays on this computer.",
            "Visual Pakku nutzt die Anmeldung für deine Pack-Repositories (auflisten, klonen, pushen). Das Token bleibt auf diesem Computer."),
        style = MaterialTheme.typography.bodySmall, color = extra.muted,
    )
}
